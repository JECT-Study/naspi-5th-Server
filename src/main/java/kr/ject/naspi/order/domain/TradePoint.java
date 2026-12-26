package kr.ject.naspi.order.domain;

import java.time.LocalDateTime;

/**
 * 캔들 집계에 쓰는 체결 기록 1건의 투영. 체결 기록 엔티티 전체를 읽지 않으려고 쓴다.
 *
 * @param tradingDay 체결된 거래일 번호
 * @param price 체결가 (원)
 * @param quantity 체결 수량 (주)
 * @param executedAt 체결 일시 (KST)
 */
public record TradePoint(int tradingDay, long price, long quantity, LocalDateTime executedAt) {
}
