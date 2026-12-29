package kr.ject.naspi.trade.application;

import java.time.LocalDateTime;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeSide;

/**
 * 체결 내역 1건.
 *
 * @param tradeId 체결 ID
 * @param stockId 종목 ID
 * @param stockName 종목 이름
 * @param stockColor 종목 프로필 색 번호 (1~10). 색 배정 전에 상장된 기존 종목이면 {@code null}
 * @param side 매매 구분
 * @param price 체결가 (1주당 원)
 * @param quantity 체결 수량 (주)
 * @param executedAt 체결 일시 (KST)
 */
public record TradeHistory(long tradeId, long stockId, String stockName, Integer stockColor,
        TradeSide side, long price, long quantity, LocalDateTime executedAt) {

    static TradeHistory of(Trade trade, LeagueStock stock) {
        return new TradeHistory(trade.getId(), trade.getStockId(), stock.name(), stock.color(),
                trade.getSide(), trade.getPrice(), trade.getQuantity(), trade.getExecutedAt());
    }
}
