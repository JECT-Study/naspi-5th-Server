package kr.ject.naspi.market.application;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 종목의 현재가 이력. 차트처럼 시점별 현재가가 필요한 곳에서 쓴다.
 *
 * @param openingPrice 리그 시작 시점의 현재가 (시초가, 원)
 * @param changes 뉴스로 현재가가 바뀐 이력. 반영 순서
 */
public record StockPriceHistory(long openingPrice, List<Change> changes) {

    /**
     * 현재가 변동 1건.
     *
     * @param tradingDay 변동 일시가 속한 거래일 번호
     * @param price 바뀐 뒤의 현재가 (원)
     * @param changedAt 변동 일시 (KST)
     */
    public record Change(int tradingDay, long price, LocalDateTime changedAt) {
    }
}
