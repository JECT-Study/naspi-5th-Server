package kr.ject.naspi.bot.domain;

/**
 * 봇이 한 방향에 내 둔 체결 대기 중인 지정가 주문.
 *
 * @param orderId 주문 ID
 * @param price 주문 가격 (원)
 * @param remainingQuantity 미체결 잔여 수량 (주)
 */
public record LiquidityBotOpenOrder(long orderId, long price, long remainingQuantity) {
}
