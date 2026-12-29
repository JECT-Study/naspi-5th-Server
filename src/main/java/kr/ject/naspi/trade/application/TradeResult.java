package kr.ject.naspi.trade.application;

import java.time.LocalDateTime;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeSide;

/**
 * 매수·매도 체결 결과.
 *
 * @param tradeId 체결 ID
 * @param stockId 종목 ID
 * @param side 매매 구분
 * @param price 체결가 (1주당 원)
 * @param quantity 체결 수량 (주)
 * @param amount 체결 금액 (원)
 * @param executedAt 체결 일시 (KST)
 */
public record TradeResult(long tradeId, long stockId, TradeSide side, long price, long quantity,
        long amount, LocalDateTime executedAt) {

    static TradeResult from(Trade trade) {
        return new TradeResult(trade.getId(), trade.getStockId(), trade.getSide(),
                trade.getPrice(), trade.getQuantity(), trade.getAmount(), trade.getExecutedAt());
    }
}
