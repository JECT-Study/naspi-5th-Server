package kr.ject.naspi.trade.api.history;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.trade.application.TradeHistory;

/**
 * 체결 내역.
 *
 * @param trades 체결 목록. 최신순
 */
record TradeHistoryResponse(
        @Schema(description = "체결 목록. 최신순. 없으면 빈 배열") List<Item> trades) {

    /**
     * 체결 1건.
     *
     * @param tradeId 체결 ID
     * @param stockId 종목 ID
     * @param stockName 종목 이름
     * @param stockColor 종목 프로필 색 번호 (1~10). 색 배정 전에 상장된 기존 종목이면 {@code null}
     * @param side 매매 구분
     * @param price 체결가
     * @param quantity 체결 수량
     * @param executedAt 체결 일시
     */
    record Item(
            @Schema(description = "체결 ID", example = "11") long tradeId,
            @Schema(description = "종목 ID", example = "1") long stockId,
            @Schema(description = "종목 이름", example = "수빈전자") String stockName,
            @Schema(description = "종목 프로필 색 번호(1~10). 번호와 색의 매핑은 프론트가 맡는다. "
                    + "색 배정 전에 상장된 기존 종목이면 null", example = "3",
                    nullable = true) Integer stockColor,
            @Schema(description = "매매 구분", allowableValues = {"BUY", "SELL"}) String side,
            @Schema(description = "체결가 (1주당 원)", example = "112000") long price,
            @Schema(description = "체결 수량 (주)", example = "10") long quantity,
            @Schema(description = "체결 일시 (KST)") LocalDateTime executedAt) {
    }

    static TradeHistoryResponse from(List<TradeHistory> trades) {
        return new TradeHistoryResponse(trades.stream()
                .map(trade -> new Item(trade.tradeId(), trade.stockId(), trade.stockName(),
                        trade.stockColor(), trade.side().name(), trade.price(),
                        trade.quantity(), trade.executedAt()))
                .toList());
    }
}
