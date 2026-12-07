package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;

class LeagueEndSchedulerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 22, 9, 0);
    private static final LocalDateTime ENDS_AT = NOW;

    private final LeagueRepository leagueRepository = mock(LeagueRepository.class);
    private final LeagueEndUseCase useCase = mock(LeagueEndUseCase.class);
    private final LeagueEndAggregationUseCase aggregationUseCase =
            mock(LeagueEndAggregationUseCase.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final Clock clock = Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(),
            ClockConfig.KST);
    private final LeagueEndScheduler scheduler = new LeagueEndScheduler(leagueRepository, useCase,
            aggregationUseCase, eventPublisher, clock);

    @Test
    @DisplayName("한 리그의 종료 상태 전환이 실패해도 다른 리그의 전환은 계속 처리된다")
    void continueAfterLeagueFailure() {
        dueLeagues(league(1L), league(2L));
        when(useCase.end(eq(1L), eq(NOW))).thenThrow(new IllegalStateException("실패"));
        when(useCase.end(eq(2L), eq(NOW))).thenReturn(true);

        scheduler.endLeagues();

        verify(useCase).end(1L, NOW);
        verify(useCase).end(2L, NOW);
        verify(eventPublisher, never()).publishEvent(new LeagueEnded(1L, ENDS_AT));
        verify(eventPublisher).publishEvent(new LeagueEnded(2L, ENDS_AT));
    }

    @Test
    @DisplayName("종료 시각이 지난 진행 중인 리그만 종료 상태 전환 대상이다")
    void onlyDueLeagues() {
        dueLeagues(league(3L));

        scheduler.catchUpOnStartup();

        verify(leagueRepository).findAllByStatusAndEndsAtLessThanEqual(LeagueStatus.STARTED, NOW);
        verify(leagueRepository, never()).findIdsByStatus(any());
        verify(useCase).end(3L, NOW);
        verifyNoMoreInteractions(useCase);
    }

    @Test
    @DisplayName("종료 상태 전환이 커밋된 뒤에 종료 알림을 발행한다")
    void publishAfterEnd() {
        dueLeagues(league(1L));
        when(useCase.end(1L, NOW)).thenReturn(true);

        scheduler.endLeagues();

        InOrder order = inOrder(useCase, eventPublisher);
        order.verify(useCase).end(1L, NOW);
        order.verify(eventPublisher).publishEvent(new LeagueEnded(1L, ENDS_AT));
    }

    @Test
    @DisplayName("종료 상태로 전환하지 않은 리그는 종료 알림을 발행하지 않는다")
    void noPublishWhenNotEnded() {
        dueLeagues(league(1L));
        when(useCase.end(1L, NOW)).thenReturn(false);

        scheduler.endLeagues();

        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("종료 알림 발행이 실패해도 결과 집계는 계속된다")
    void aggregateEvenIfPublishFails() {
        dueLeagues(league(1L));
        when(useCase.end(1L, NOW)).thenReturn(true);
        doThrow(new IllegalStateException("발행 실패")).when(eventPublisher)
                .publishEvent(any(Object.class));
        when(leagueRepository.findIdsEndedWithoutResult()).thenReturn(List.of(1L));

        scheduler.endLeagues();

        verify(aggregationUseCase).aggregate(1L, NOW);
    }

    @Test
    @DisplayName("종료 상태이지만 결과가 없는 리그를 집계 대상으로 삼는다")
    void aggregateEndedLeaguesWithoutResult() {
        dueLeagues();
        when(leagueRepository.findIdsEndedWithoutResult()).thenReturn(List.of(4L, 5L));

        scheduler.endLeagues();

        verify(aggregationUseCase).aggregate(4L, NOW);
        verify(aggregationUseCase).aggregate(5L, NOW);
    }

    @Test
    @DisplayName("한 리그의 집계가 실패해도 다른 리그의 집계는 계속 처리된다")
    void continueAfterAggregationFailure() {
        dueLeagues();
        when(leagueRepository.findIdsEndedWithoutResult()).thenReturn(List.of(4L, 5L));
        when(aggregationUseCase.aggregate(eq(4L), eq(NOW)))
                .thenThrow(new IllegalStateException("실패"));

        scheduler.endLeagues();

        verify(aggregationUseCase).aggregate(5L, NOW);
    }

    @Test
    @DisplayName("집계가 실패한 리그는 종료 알림을 다시 보내지 않고 다음 실행에서 집계만 다시 한다")
    void retryAggregationWithoutRepublish() {
        League due = league(1L);
        when(leagueRepository.findAllByStatusAndEndsAtLessThanEqual(LeagueStatus.STARTED, NOW))
                .thenReturn(List.of(due)).thenReturn(List.of());
        when(useCase.end(1L, NOW)).thenReturn(true);
        when(leagueRepository.findIdsEndedWithoutResult()).thenReturn(List.of(1L));
        when(aggregationUseCase.aggregate(1L, NOW)).thenThrow(new IllegalStateException("실패"))
                .thenReturn(true);

        scheduler.endLeagues();
        scheduler.endLeagues();

        verify(eventPublisher, times(1)).publishEvent(new LeagueEnded(1L, ENDS_AT));
        verify(aggregationUseCase, times(2)).aggregate(1L, NOW);
    }

    @Test
    @DisplayName("집계가 실패해도 결과 집계 중 상태가 길게 이어지지 않도록 매분 0초(KST)에 실행한다")
    void runsEveryMinute() throws NoSuchMethodException {
        Scheduled scheduled = LeagueEndScheduler.class.getDeclaredMethod("endLeagues")
                .getAnnotation(Scheduled.class);

        assertThat(scheduled.cron()).isEqualTo("0 * * * * *");
        assertThat(scheduled.zone()).isEqualTo("Asia/Seoul");
    }

    private void dueLeagues(League... leagues) {
        when(leagueRepository.findAllByStatusAndEndsAtLessThanEqual(LeagueStatus.STARTED, NOW))
                .thenReturn(List.of(leagues));
    }

    private static League league(long id) {
        League league = mock(League.class);
        when(league.getId()).thenReturn(id);
        when(league.getEndsAt()).thenReturn(ENDS_AT);
        return league;
    }
}
