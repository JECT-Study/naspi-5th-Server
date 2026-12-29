package kr.ject.naspi.trade.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.TradingDayChangeUseCase;
import kr.ject.naspi.trade.domain.TradeOrder;
import kr.ject.naspi.trade.domain.TradeSide;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TradeServiceTest {

    private static final long MEMBER = 7L;
    private static final long LEAGUE = 3L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 16, 9, 0, 1);
    private static final TradeOrder ORDER =
            new TradeOrder(LEAGUE, 21L, 5L, TradeSide.BUY, 10, "r1");
    private static final TradeResult RESULT =
            new TradeResult(11L, 5L, TradeSide.BUY, 100_000, 10, 1_000_000, NOW);

    @Mock
    private LeagueQueryService leagueQueryService;

    @Mock
    private TradeExecutionService tradeExecutionService;

    @Mock
    private TradingDayChangeUseCase tradingDayChangeUseCase;

    @Spy
    private Clock clock = Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST);

    @InjectMocks
    private TradeService service;

    @Test
    @DisplayName("주문하는 플레이어는 로그인 회원이 리그에서 가진 플레이어로 정한다")
    void usesPlayerOfLoginMember() {
        given(leagueQueryService.findPlayerId(MEMBER, LEAGUE)).willReturn(Optional.of(21L));
        given(tradeExecutionService.execute(ORDER)).willReturn(RESULT);

        assertThat(trade()).isEqualTo(RESULT);
        then(tradingDayChangeUseCase).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 주문할 수 없다")
    void rejectsMemberNotInLeague() {
        given(leagueQueryService.findPlayerId(MEMBER, LEAGUE)).willReturn(Optional.empty());

        assertRejected(ErrorCode.FORBIDDEN);
        then(tradeExecutionService).should(never()).execute(any());
    }

    @Test
    @DisplayName("09:00 이후 거래일 전환 전에 들어온 주문은 거절하지 않고 전환을 끝낸 뒤 새 거래일의 주문으로 체결한다")
    void changesTradingDayThenTrades() {
        given(leagueQueryService.findPlayerId(MEMBER, LEAGUE)).willReturn(Optional.of(21L));
        given(tradeExecutionService.execute(ORDER))
                .willThrow(new NaspiBizException(ErrorCode.TRADING_DAY_CHANGE_PENDING))
                .willReturn(RESULT);

        assertThat(trade()).isEqualTo(RESULT);
        then(tradingDayChangeUseCase).should().change(LEAGUE, NOW);
    }

    @Test
    @DisplayName("거래일 전환에 실패하면 종가가 확정되지 않았으므로 체결하지 않는다")
    void rejectsWhenChangeFails() {
        given(leagueQueryService.findPlayerId(MEMBER, LEAGUE)).willReturn(Optional.of(21L));
        given(tradeExecutionService.execute(ORDER))
                .willThrow(new NaspiBizException(ErrorCode.TRADING_DAY_CHANGE_PENDING));
        willThrow(new IllegalStateException("전환 실패"))
                .given(tradingDayChangeUseCase).change(LEAGUE, NOW);

        assertRejected(ErrorCode.TRADING_DAY_CHANGE_PENDING);
        then(tradeExecutionService).should(times(1)).execute(ORDER);
    }

    @Test
    @DisplayName("자산 부족 같은 다른 거절은 다시 시도하지 않고 그대로 알린다")
    void propagatesOtherRejections() {
        given(leagueQueryService.findPlayerId(MEMBER, LEAGUE)).willReturn(Optional.of(21L));
        given(tradeExecutionService.execute(ORDER))
                .willThrow(new NaspiBizException(ErrorCode.INSUFFICIENT_DEPOSIT));

        assertRejected(ErrorCode.INSUFFICIENT_DEPOSIT);
        then(tradingDayChangeUseCase).shouldHaveNoInteractions();
    }

    private TradeResult trade() {
        return service.trade(MEMBER, LEAGUE, 5L, TradeSide.BUY, 10, "r1");
    }

    private void assertRejected(ErrorCode code) {
        assertThatThrownBy(this::trade).isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(code);
    }
}
