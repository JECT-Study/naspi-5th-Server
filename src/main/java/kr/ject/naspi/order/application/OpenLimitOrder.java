package kr.ject.naspi.order.application;

import kr.ject.naspi.order.domain.OrderSide;

/**
 * 플레이어의 체결 대기 중인 지정가 주문.
 *
 * @param orderId 주문 ID
 * @param stockId 종목 ID
 * @param side 매매 구분
 * @param price 주문 가격 (원)
 * @param remainingQuantity 미체결 잔여 수량 (주)
 */
public record OpenLimitOrder(long orderId, long stockId, OrderSide side, long price,
        long remainingQuantity) {
}
