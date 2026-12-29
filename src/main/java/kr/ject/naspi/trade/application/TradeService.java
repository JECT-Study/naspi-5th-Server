package kr.ject.naspi.trade.application;

import java.time.Clock;
import java.time.LocalDateTime;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.TradingDayChangeUseCase;
import kr.ject.naspi.trade.domain.TradeOrder;
import kr.ject.naspi.trade.domain.TradeSide;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 로그인 회원의 매수·매도 요청 (ORD-02).
 *
 * <p>클라이언트가 보낸 플레이어 ID를 믿지 않고, 로그인 회원이 리그에서 가진 플레이어를 직접 찾아 쓴다.
 *
 * <p>09:00 이후 거래일 전환이 아직 처리되지 않았으면 주문을 거절하지 않고, 전환을 먼저 끝낸 뒤 새 거래일의 주문으로
 * 처리한다 (MKT-06). 전환과 체결은 각자의 트랜잭션이므로 이 서비스는 트랜잭션을 열지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TradeService {

    private final LeagueQueryService leagueQueryService;
    private final TradeExecutionService tradeExecutionService;
    private final TradingDayChangeUseCase tradingDayChangeUseCase;
    private final Clock clock;

    /**
     * 로그인 회원이 종목을 현재가로 매수하거나 매도한다.
     *
     * @param memberId 로그인한 회원 ID
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param side 매매 구분
     * @param quantity 주문 수량 (주)
     * @param requestId 중복 요청 방지용 ID
     * @return 체결 결과
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나({@link ErrorCode#FORBIDDEN}),
     *     {@link TradeExecutionService#execute}가 거절하는 경우
     */
    public TradeResult trade(long memberId, long leagueId, long stockId, TradeSide side,
            long quantity, String requestId) {
        long playerId = leagueQueryService.findPlayerId(memberId, leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.FORBIDDEN));
        TradeOrder order =
                new TradeOrder(leagueId, playerId, stockId, side, quantity, requestId);
        try {
            return tradeExecutionService.execute(order);
        } catch (NaspiBizException e) {
            if (e.getErrorCode() != ErrorCode.TRADING_DAY_CHANGE_PENDING) {
                throw e;
            }
            changeTradingDay(leagueId, e);
            return tradeExecutionService.execute(order);
        }
    }

    /** 전환이 실패하면 직전 거래일 종가가 확정되지 않은 상태라 체결하지 않고 처음 예외로 끝낸다. */
    private void changeTradingDay(long leagueId, NaspiBizException pending) {
        try {
            tradingDayChangeUseCase.change(leagueId, LocalDateTime.now(clock));
        } catch (RuntimeException e) {
            log.error("체결 전 거래일 전환에 실패했습니다. leagueId={}", leagueId, e);
            throw pending;
        }
    }
}
