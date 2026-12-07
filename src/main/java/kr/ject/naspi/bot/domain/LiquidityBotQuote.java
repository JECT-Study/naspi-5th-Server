package kr.ject.naspi.bot.domain;

/**
 * 유동성 봇의 호가. 호가 산정 기준 가격에서 가격 차만큼 떨어진 매수·매도 가격이다.
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "주문 가격 산정"): 가격 차 = max(100원, 호가 산정 기준 가격 × 1%의
 * 100원 미만 절사값), 매수 가격 = 기준 가격 - 가격 차, 매도 가격 = 기준 가격 + 가격 차. 당일 상한가 또는
 * 하한가를 벗어나면 {@link #within}으로 상·하한가를 적용한다.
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

    /**
     * 매수·매도 가격이 당일 상·하한가를 벗어나면 상·하한가로 보정한다. 기준 가격은 보정하지 않는다.
     *
     * @param lowerLimitPrice 하한가 (원)
     * @param upperLimitPrice 상한가 (원)
     * @return 보정한 호가
     */
    public LiquidityBotQuote within(long lowerLimitPrice, long upperLimitPrice) {
        return new LiquidityBotQuote(referencePrice,
                clamp(bidPrice, lowerLimitPrice, upperLimitPrice),
                clamp(askPrice, lowerLimitPrice, upperLimitPrice));
    }

    private static long clamp(long price, long lower, long upper) {
        return Math.max(lower, Math.min(upper, price));
    }
}
