package kr.ject.naspi.trade.domain;

/**
 * 현재가 매수·매도 주문. 가격은 받지 않으며 저장하지도 않는다.
 *
 * @param leagueId 리그 ID
 * @param playerId 주문하는 플레이어 ID
 * @param stockId 종목 ID
 * @param side 매매 구분
 * @param quantity 주문 수량 (주)
 * @param requestId 중복 요청 방지용 ID
 */
public record TradeOrder(long leagueId, long playerId, long stockId, TradeSide side,
        long quantity, String requestId) {
}
