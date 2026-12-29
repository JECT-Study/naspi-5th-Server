package kr.ject.naspi.trade.application;

/**
 * 체결 완료 이벤트. 체결 트랜잭션 안에서 발행하며, websocket이 커밋 이후 주문자의 자산과 종목 거래량을 발행한다.
 *
 * <p>정책 (docs/policies/v1/domain/order.md "주문 알림"): 체결 결과는 요청의 응답으로 안내하므로 알림은 보내지 않는다.
 *
 * @param leagueId 리그 ID
 * @param stockId 종목 ID
 * @param playerId 주문한 플레이어 ID
 */
public record TradeCompleted(long leagueId, long stockId, long playerId) {
}
