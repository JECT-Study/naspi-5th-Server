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
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final Clock clock = Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(),
            ClockConfig.KST);
    private final LeagueEndScheduler scheduler =
            new LeagueEndScheduler(leagueRepository, useCase, eventPublisher, clock);

    @Test
    @DisplayName("한 리그의 종료가 실패해도 다른 리그의 종료는 계속 처리된다")
    void continueAfterLeagueFailure() {
        dueLeagues(league(1L), league(2L));
        when(useCase.end(eq(1L), eq(NOW))).thenThrow(new IllegalStateException("실패"));
        when(useCase.end(eq(2L), eq(NOW))).thenReturn(true);

        scheduler.endLeagues();

        verify(useCase).end(1L, NOW);
        verify(useCase).end(2L, NOW);
    }

    @Test
    @DisplayName("종료 시각이 지난 진행 중인 리그만 종료 대상이다")
    void onlyDueLeagues() {
        dueLeagues(league(3L));

        scheduler.catchUpOnStartup();

        verify(leagueRepository).findAllByStatusAndEndsAtLessThanEqual(LeagueStatus.STARTED, NOW);
        verify(leagueRepository, never()).findIdsByStatus(any());
        verify(useCase).end(3L, NOW);
        verifyNoMoreInteractions(useCase);
    }

    @Test
    @DisplayName("리그는 종료 시각에 끝나므로 결과 산정 전에 종료 알림을 먼저 발행하고 종료 처리한다")
    void publishBeforeEnd() {
        dueLeagues(league(1L));

        scheduler.endLeagues();

        InOrder order = inOrder(eventPublisher, useCase);
        order.verify(eventPublisher).publishEvent(new LeagueEnded(1L, ENDS_AT));
        order.verify(useCase).end(1L, NOW);
    }

    @Test
    @DisplayName("종료 알림 발행이 실패해도 리그 종료 처리는 계속된다")
    void endEvenIfPublishFails() {
        dueLeagues(league(1L));
        doThrow(new IllegalStateException("발행 실패")).when(eventPublisher)
                .publishEvent(any(Object.class));

        scheduler.endLeagues();

        verify(useCase).end(1L, NOW);
    }

    @Test
    @DisplayName("종료 처리가 실패한 리그는 다음 실행에서 종료 알림과 종료 처리를 다시 한다")
    void retryPublishesAgain() {
        dueLeagues(league(1L));
        when(useCase.end(eq(1L), eq(NOW))).thenThrow(new IllegalStateException("실패"))
                .thenReturn(true);

        scheduler.endLeagues();
        scheduler.endLeagues();

        verify(eventPublisher, times(2))
                .publishEvent(new LeagueEnded(1L, ENDS_AT));
        verify(useCase, times(2)).end(1L, NOW);
    }

    @Test
    @DisplayName("종료 처리가 실패해도 결과 집계 중 상태가 길게 이어지지 않도록 매분 0초(KST)에 실행한다")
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
