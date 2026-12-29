package kr.ject.naspi.trade.api.execution;

import io.swagger.v3.oas.annotations.media.Schema;
import kr.ject.naspi.trade.domain.TradeSide;

/**
 * 매수·매도 요청. 누락된 숫자는 0으로 들어와 도메인 검증에서 거절된다.
 *
 * @param stockId 종목 ID
 * @param side 매매 구분
 * @param quantity 주문 수량 (주)
 * @param requestId 중복 요청 방지용 ID
 */
record TradeRequest(
        @Schema(description = "종목 ID", example = "1") long stockId,
        @Schema(description = "매매 구분 (BUY 매수, SELL 매도)", example = "BUY") TradeSide side,
        @Schema(description = "주문 수량 (1주 이상)", example = "10") long quantity,
        @Schema(description = "중복 요청 방지용 ID (1~64자). 주문마다 새로 만들고 재시도에는 같은 값을 보낸다",
                example = "0b9f6c1e-6a55-4d0e-9a3c-0f6f3f0f7a11") String requestId) {
}
