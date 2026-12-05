package kr.ject.naspi.bot.domain;

/**
 * 유동성 봇의 호가. 호가 산정 기준 가격에서 가격 차만큼 떨어진 매수·매도 가격이다.
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "주문 가격 산정"): 가격 차 = max(100원, 호가 산정 기준 가격 × 1%의
 * 100원 미만 절사값), 매수 가격 = 기준 가격 - 가격 차, 매도 가격 = 기준 가격 + 가격 차. 상·하한가 보정은
 * 하지 않는다 (정기 실행에서 처리).
 *
 * @param referencePrice 호가 산정 기준 가격 (원)
 * @param bidPrice 매수 가격 (원)
 * @param askPrice 매도 가격 (원)
 */
public record LiquidityBotQuote(long referencePrice, long bidPrice, long askPrice) {

    /** 리그 시작 시 초기 주문의 호가 산정 기준 가격 (시초가, 원). */
    public static final long OPENING_REFERENCE_PRICE = 10_000;

    /** 호가 단위이자 최소 가격 차 (원). */
    private static final long TICK = 100;

    /** 종목별 매수·매도 목표 잔량 (주). 초기 주문 수량이다. */
    public static final long TARGET_QUANTITY = 50;

    /**
     * 기준 가격 주변의 매수·매도 호가를 계산한다.
     *
     * @param referencePrice 호가 산정 기준 가격 (원)
     * @return 호가
     */
    public static LiquidityBotQuote around(long referencePrice) {
        long gap = Math.max(TICK, referencePrice / 100 / TICK * TICK);
        return new LiquidityBotQuote(referencePrice, referencePrice - gap, referencePrice + gap);
    }

    /**
     * 리그 시작 초기 주문의 호가를 계산한다. 기준 가격은 시초가다.
     *
     * @return 호가 (매수 9,900원, 매도 10,100원)
     */
    public static LiquidityBotQuote opening() {
        return around(OPENING_REFERENCE_PRICE);
    }
}
