package kr.ject.naspi.trade.api.candle;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import kr.ject.naspi.trade.application.CandleView;

/**
 * 캔들 조회 응답의 봉 하나. 필드 이름·순서는 웹소켓 캔들 토픽의 {@code Candle}과 같다. 금액은 원, 수량은 주
 * 단위.
 *
 * @param startedAt 봉 시작 시각 (KST)
 * @param openPrice 시가
 * @param highPrice 고가
 * @param lowPrice 저가
 * @param closePrice 종가
 * @param volume 거래량
 */
record CandleResponse(
        @Schema(description = "봉 시작 시각 (KST)", example = "2026-11-09T14:20:00")
        LocalDateTime startedAt,
        @Schema(description = "시가(원). 봉 시작 시점의 현재가", example = "100000")
        long openPrice,
        @Schema(description = "고가(원)", example = "112000") long highPrice,
        @Schema(description = "저가(원)", example = "100000") long lowPrice,
        @Schema(description = "종가(원). 봉이 끝날 때의 현재가. 진행 중인 봉이면 지금 현재가",
                example = "108000")
        long closePrice,
        @Schema(description = "거래량(주). 체결이 없으면 0", example = "12") long volume) {

    static CandleResponse from(CandleView view) {
        return new CandleResponse(view.startedAt(), view.openPrice(), view.highPrice(),
                view.lowPrice(), view.closePrice(), view.volume());
    }
}
