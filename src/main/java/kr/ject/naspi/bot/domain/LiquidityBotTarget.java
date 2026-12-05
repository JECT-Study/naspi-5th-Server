package kr.ject.naspi.bot.domain;

/**
 * 유동성 봇의 종목별 매수·매도 목표 수량.
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "주문 수량 및 금액 산정"): 목표 잔량은 종목별 매수·매도 각각 50주다.
 * {@code 종목별 매수 예산 = 전체 보유 현금 × 90% ÷ 상장 종목 수},
 * {@code 매수 목표 수량 = min(50주, 종목별 매수 예산 ÷ 최종 매수 가격의 소수점 이하 절사 수량)},
 * {@code 매도 목표 수량 = min(50주, 해당 종목의 전체 보유 수량)}.
 *
 * <p>목표 산정에는 기존 주문에 예약된 현금·주식도 전체 보유 자산에 포함한다. 입력은 예약분을 이미 포함한
 * 예수금·보유 수량이므로 예약금·예약 수량을 다시 더하지 않는다 (중복 합산 금지).
 *
 * @param buyQuantity 매수 목표 수량 (주)
 * @param sellQuantity 매도 목표 수량 (주)
 */
public record LiquidityBotTarget(long buyQuantity, long sellQuantity) {

    /** 종목별 매수·매도 목표 잔량 (주). 유지할 미체결 잔량의 목표이며 실행마다 추가하는 수량이 아니다. */
    public static final long TARGET_QUANTITY = 50;

    /**
     * 목표 수량을 산정한다.
     *
     * @param totalCash 전체 보유 현금 (원). 예약금 포함 예수금
     * @param totalHoldingQuantity 해당 종목의 전체 보유 수량 (주). 예약 수량 포함
     * @param listedStockCount 리그의 상장 종목 수
     * @param bidPrice 상·하한가 보정 후 최종 매수 가격 (원)
     * @return 목표 수량
     * @throws IllegalArgumentException 현금·보유 수량이 음수이거나 종목 수·가격이 1 미만인 경우
     */
    public static LiquidityBotTarget of(long totalCash, long totalHoldingQuantity,
            int listedStockCount, long bidPrice) {
        if (totalCash < 0 || totalHoldingQuantity < 0 || listedStockCount < 1 || bidPrice < 1) {
            throw new IllegalArgumentException("목표 수량 산정 입력이 올바르지 않습니다: cash="
                    + totalCash + ", quantity=" + totalHoldingQuantity + ", stocks="
                    + listedStockCount + ", bid=" + bidPrice);
        }
        long budget = Math.multiplyExact(totalCash, 90L) / 100 / listedStockCount;
        return new LiquidityBotTarget(Math.min(TARGET_QUANTITY, budget / bidPrice),
                Math.min(TARGET_QUANTITY, totalHoldingQuantity));
    }

    /**
     * 접수 직전 주문 가능 현금으로 실제 접수할 매수 수량을 구한다. 0이면 매수 제출을 보류한다.
     * 매수 예약 거절 조건({@code 수량 > 주문 가능 현금 ÷ 가격})과 같은 식이라 예약이 거절되지 않는다.
     *
     * @param target 매수 목표 수량
     * @param orderableCash 주문 가능 현금 (원). 예약금 제외
     * @param bidPrice 최종 매수 가격 (원)
     * @return 접수할 수량
     */
    public static long submittableBuyQuantity(long target, long orderableCash, long bidPrice) {
        return Math.max(0, Math.min(target, orderableCash / bidPrice));
    }

    /**
     * 접수 직전 매도 가능 수량으로 실제 접수할 매도 수량을 구한다. 0이면 매도 제출을 보류한다.
     *
     * @param target 매도 목표 수량
     * @param orderableQuantity 매도 가능 수량 (주). 예약 수량 제외
     * @return 접수할 수량
     */
    public static long submittableSellQuantity(long target, long orderableQuantity) {
        return Math.max(0, Math.min(target, orderableQuantity));
    }
}
