package kr.ject.naspi.bot.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotSchedulerTest {

    private final LeagueQueryService leagueQueryService = mock(LeagueQueryService.class);
    private final LiquidityBotRunService runService = mock(LiquidityBotRunService.class);
    private final LiquidityBotScheduler scheduler =
            new LiquidityBotScheduler(leagueQueryService, runService);

    @Test
    @DisplayName("한 리그의 봇 실행이 실패해도 나머지 리그는 계속 실행한다")
    void continuesWhenOneLeagueFails() {
        when(leagueQueryService.findStartedLeagueIds()).thenReturn(List.of(1L, 2L, 3L));
        when(runService.runIfDue(1L)).thenThrow(new IllegalStateException("실패"));
        when(runService.runIfDue(2L))
                .thenThrow(new NaspiBizException(ErrorCode.TRADING_DAY_CHANGE_PENDING));
        when(runService.runIfDue(3L)).thenReturn(true);

        scheduler.runLeagues();

        verify(runService).runIfDue(1L);
        verify(runService).runIfDue(2L);
        verify(runService).runIfDue(3L);
    }

    @Test
    @DisplayName("서버가 내려가 있어 놓친 실행은 기동 직후 1회 실행한다")
    void catchesUpOnStartup() {
        when(leagueQueryService.findStartedLeagueIds()).thenReturn(List.of(1L));

        scheduler.catchUpOnStartup();

        verify(runService).runIfDue(1L);
    }
}
