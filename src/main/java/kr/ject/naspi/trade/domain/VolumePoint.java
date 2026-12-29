package kr.ject.naspi.trade.domain;

import java.time.LocalDateTime;

/**
 * 캔들 집계에 쓰는 체결 수량 1건. 체결 기록 엔티티 전체를 읽지 않으려고 쓴다.
 *
 * @param tradingDay 체결된 거래일 번호
 * @param quantity 체결 수량 (주)
 * @param at 체결 일시 (KST)
 */
public record VolumePoint(int tradingDay, long quantity, LocalDateTime at) {
}
