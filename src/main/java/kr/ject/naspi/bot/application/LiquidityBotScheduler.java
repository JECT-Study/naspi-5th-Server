package kr.ject.naspi.bot.application;

import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 10초마다 진행 중인 리그의 유동성 봇 정기 실행 회차를 확인한다. 회차 계산과 중복 실행 판정은
 * {@link LiquidityBotRunService}가 하므로 서버 재시작 동안 놓친 회차는 기동 직후와 다음 폴링에서 1회 실행된다.
 *
 * <p>리그마다 별도 트랜잭션으로 처리하며, 한 리그가 실패해도 나머지는 계속 처리한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBooleanProperty(name = "naspi.scheduling.enabled", matchIfMissing = true)
class LiquidityBotScheduler {

    private final LeagueQueryService leagueQueryService;
    private final LiquidityBotRunService runService;

    @Scheduled(cron = "*/10 * * * * *", zone = "Asia/Seoul")
    void runLeagues() {
        runAll();
    }

    @EventListener(ApplicationReadyEvent.class)
    void catchUpOnStartup() {
        runAll();
    }

    void runAll() {
        int ran = 0;
        for (long leagueId : leagueQueryService.findStartedLeagueIds()) {
            try {
                if (runService.runIfDue(leagueId)) {
                    ran++;
                }
            } catch (NaspiBizException e) {
                if (e.getErrorCode() == ErrorCode.TRADING_DAY_CHANGE_PENDING
                        || e.getErrorCode() == ErrorCode.LEAGUE_ALREADY_ENDED) {
                    log.debug("유동성 봇 실행을 건너뜁니다. leagueId={}, code={}", leagueId,
                            e.getErrorCode());
                } else {
                    log.error("유동성 봇 실행에 실패했습니다. leagueId={}", leagueId, e);
                }
            } catch (RuntimeException e) {
                log.error("유동성 봇 실행에 실패했습니다. leagueId={}", leagueId, e);
            }
        }
        if (ran > 0) {
            log.info("유동성 봇 정기 실행 {}건을 처리했습니다.", ran);
        }
    }
}
