package kr.ject.naspi.asset.application;

/**
 * 한 플레이어의 현금과 한 종목 보유 주식의 주문 가능 여부 조회 결과. 금액은 원, 수량은 주 단위.
 * 목표 수량 산정(예약분 포함 전체)과 접수 직전 확인(예약분 제외)에 함께 쓴다.
 *
 * @param deposit 예수금. 예약금을 포함한 전체 현금
 * @param orderableDeposit 주문 가능 현금 ({@code 예수금 - 예약금})
 * @param quantity 종목 보유 수량. 예약 수량 포함. 보유한 적이 없으면 0
 * @param orderableQuantity 종목 매도 주문 가능 수량. 자사주는 최소 유지분 1,000주 제외
 */
public record OrderableAsset(long deposit, long orderableDeposit, long quantity,
        long orderableQuantity) {
}
