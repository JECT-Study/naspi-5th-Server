package kr.ject.naspi.league.application;

import java.time.Clock;
import java.time.LocalDateTime;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매분 0초(KST)에 종료 시각이 지난 진행 중인 리그를 종료 상태로 전환하고, 종료 상태이지만 결과가 없는 리그를
 * 집계한다. 서버가 내려가 있어 놓친 종료와 집계는 기동 직후 보정한다. 종료 시각은 항상 09:00 정각이므로 매분
 * 실행하면 최대 1분 안에 전환되고, 실패한 집계는 다음 분에 다시 처리되어 결과 집계 중(215) 상태가 길게 이어지지
 * 않는다.
 *
 * <p>1단계: 리그마다 종료 상태 전환({@link LeagueEndUseCase#end})을 별도 트랜잭션으로 먼저 커밋하고, 전환된
 * 리그에 한해 커밋 뒤 트랜잭션 밖에서 종료 이벤트({@link LeagueEnded})를 한 번 발행한다. 전환 이후에는 종료 상태가
 * 확정되어 있으므로 알림이 중복되지 않는다. 발행 실패(동기 리스너 예외, 비동기 실행 거절 등)는 기록만 하고
 * 집계를 계속한다. 알림이 빠져도 클라이언트는 차단 응답(212)으로 결과 화면에 들어온다.
 *
 * <p>2단계: 종료 상태이고 결과 스냅샷이 없는 리그를 집계({@link LeagueEndAggregationUseCase#aggregate})한다.
 * 집계 완료는 알림하지 않는다. 클라이언트는 결과 API로 확인한다.
 *
 * <p>리그마다 별도 트랜잭션으로 처리하며, 한 리그가 실패해도 나머지는 계속 처리한다. 전환에 실패한 리그는 진행 중
 * 상태로, 집계에 실패한 리그는 결과 없는 종료 상태로 남아 다음 실행에서 다시 처리된다. 같은 시각에 도는 거래일
 * 전환과는 리그 락으로 직렬화되고, 종료 후 집계가 밀린 전환을 스스로 보정하므로 두 스케줄러의 실행 순서에 의존하지
 * 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBooleanProperty(name = "naspi.scheduling.enabled", matchIfMissing = true)
class LeagueEndScheduler {

    private final LeagueRepository leagueRepository;
    private final LeagueEndUseCase leagueEndUseCase;
    private final LeagueEndAggregationUseCase leagueEndAggregationUseCase;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    void endLeagues() {
        endAll();
    }

    @EventListener(ApplicationReadyEvent.class)
    void catchUpOnStartup() {
        endAll();
    }

    void endAll() {
        LocalDateTime now = LocalDateTime.now(clock);
        int ended = 0;
        for (League league : leagueRepository.findAllByStatusAndEndsAtLessThanEqual(
                LeagueStatus.STARTED, now)) {
            long leagueId = league.getId();
            try {
                if (leagueEndUseCase.end(leagueId, now)) {
                    ended++;
                    publishEnded(leagueId, league.getEndsAt());
                }
            } catch (RuntimeException e) {
                log.error("리그 종료 상태 전환에 실패했습니다. leagueId={}", leagueId, e);
            }
        }
        int aggregated = 0;
        for (long leagueId : leagueRepository.findIdsEndedWithoutResult()) {
            try {
                if (leagueEndAggregationUseCase.aggregate(leagueId, now)) {
                    aggregated++;
                }
            } catch (RuntimeException e) {
                log.error("리그 종료 집계에 실패했습니다. 다음 실행에서 다시 처리합니다. leagueId={}",
                        leagueId, e);
            }
        }
        if (ended > 0 || aggregated > 0) {
            log.info("리그 종료 전환 {}건, 집계 {}건을 처리했습니다.", ended, aggregated);
        }
    }

    private void publishEnded(long leagueId, LocalDateTime endsAt) {
        try {
            eventPublisher.publishEvent(new LeagueEnded(leagueId, endsAt));
        } catch (RuntimeException e) {
            log.warn("리그 종료 알림 발행에 실패했습니다. 집계는 계속합니다. leagueId={}", leagueId, e);
        }
    }
}
