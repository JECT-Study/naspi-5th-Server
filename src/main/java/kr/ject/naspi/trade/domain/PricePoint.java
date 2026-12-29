package kr.ject.naspi.trade.domain;

import java.time.LocalDateTime;

/**
 * 캔들 집계에 쓰는 현재가 변동 1건.
 *
 * @param tradingDay 변동 일시가 속한 거래일 번호
 * @param price 바뀐 뒤의 현재가 (원)
 * @param at 변동 일시 (KST)
 */
public record PricePoint(int tradingDay, long price, LocalDateTime at) {
}
