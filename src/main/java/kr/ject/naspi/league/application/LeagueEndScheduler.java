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
 * 매분 0초(KST)에 종료 시각이 지난 진행 중인 리그를 종료한다. 서버가 내려가 있어 놓친 종료는 기동 직후 보정한다.
 * 종료 시각은 항상 09:00 정각이므로 매분 실행해도 정각에 처리되고, 실패한 리그는 다음 분에 다시 처리되어 결과
 * 집계 중(215) 상태가 길게 이어지지 않는다.
 *
 * <p>리그마다 먼저 종료 이벤트({@link LeagueEnded})를 발행하고 종료 처리({@link LeagueEndUseCase#end})를 한다.
 * 프론트가 결과 산정 전에 "계산 중" 안내를 띄울 수 있도록 트랜잭션 밖에서 미리 발행한다. 발행 실패(동기 리스너 예외,
 * 비동기 실행 거절 등)는 기록만 하고 종료 처리를 계속한다. 알림이 빠져도 클라이언트는 종료 후 차단 응답(212)으로
 * 결과 화면에 들어온다. 종료 처리가 실패하면 다음 실행에서 다시 발행하므로 알림이 중복될 수 있다.
 *
 * <p>리그마다 별도 트랜잭션으로 처리하며, 한 리그가 실패해도 나머지는 계속 처리한다. 실패한 리그는 진행 중 상태로
 * 남아 다음 실행에서 다시 처리된다. 같은 시각에 도는 거래일 전환과는 리그 락으로 직렬화되고, 종료 처리가 밀린 전환을
 * 스스로 보정하므로 두 스케줄러의 실행 순서에 의존하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBooleanProperty(name = "naspi.scheduling.enabled", matchIfMissing = true)
class LeagueEndScheduler {

    private final LeagueRepository leagueRepository;
    private final LeagueEndUseCase leagueEndUseCase;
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
            publishEnded(leagueId, league.getEndsAt());
            try {
                if (leagueEndUseCase.end(leagueId, now)) {
                    ended++;
                }
            } catch (RuntimeException e) {
                log.error("리그 종료에 실패했습니다. leagueId={}", leagueId, e);
            }
        }
        if (ended > 0) {
            log.info("리그 종료 {}건을 처리했습니다.", ended);
        }
    }

    private void publishEnded(long leagueId, LocalDateTime endsAt) {
        try {
            eventPublisher.publishEvent(new LeagueEnded(leagueId, endsAt));
        } catch (RuntimeException e) {
            log.warn("리그 종료 알림 발행에 실패했습니다. 종료 처리는 계속합니다. leagueId={}", leagueId, e);
        }
    }
}
