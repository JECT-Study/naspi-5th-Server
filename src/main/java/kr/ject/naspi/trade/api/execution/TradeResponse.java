package kr.ject.naspi.trade.api.execution;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import kr.ject.naspi.trade.application.TradeResult;

/**
 * 매수·매도 체결 결과.
 *
 * @param tradeId 체결 ID
 * @param stockId 종목 ID
 * @param side 매매 구분
 * @param price 체결가
 * @param quantity 체결 수량
 * @param amount 체결 금액
 * @param executedAt 체결 일시
 */
record TradeResponse(
        @Schema(description = "체결 ID", example = "11") long tradeId,
        @Schema(description = "종목 ID", example = "1") long stockId,
        @Schema(description = "매매 구분", allowableValues = {"BUY", "SELL"}) String side,
        @Schema(description = "체결가 (1주당 원)", example = "112000") long price,
        @Schema(description = "체결 수량 (주). 요청 수량과 같다", example = "10") long quantity,
        @Schema(description = "체결 금액 (원)", example = "1120000") long amount,
        @Schema(description = "체결 일시 (KST)") LocalDateTime executedAt) {

    static TradeResponse from(TradeResult result) {
        return new TradeResponse(result.tradeId(), result.stockId(), result.side().name(),
                result.price(), result.quantity(), result.amount(), result.executedAt());
    }
}
