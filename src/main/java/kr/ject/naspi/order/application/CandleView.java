package kr.ject.naspi.order.application;

import java.time.LocalDateTime;

/**
 * 캔들 조회 결과의 봉 하나.
 *
 * @param startedAt 봉 시작 시각 (KST)
 * @param openPrice 시가 (원)
 * @param highPrice 고가 (원)
 * @param lowPrice 저가 (원)
 * @param closePrice 종가 (원)
 * @param volume 거래량 (주)
 */
public record CandleView(LocalDateTime startedAt, long openPrice, long highPrice, long lowPrice,
        long closePrice, long volume) {
}
