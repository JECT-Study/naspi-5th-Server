package kr.ject.naspi.bot.domain;

import java.time.Duration;

/**
 * 유동성 봇의 호가 산정 기준 가격 선택 규칙.
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "호가 산정 기준 가격"): 정기 실행은 최근 15분 체결량이 20주 이상이면
 * 그 구간 VWAP(Σ(체결 가격 × 체결 수량) ÷ Σ체결 수량), 20주 미만이면 직전 호가 산정 기준 가격이다. 선택한 가격은 100원 단위로 반올림하며 50원은 올린다.
 * 거래일 전환 시 주문은 해당 거래일 기준가다.
 */
public final class LiquidityBotReferencePrice {

    /** VWAP를 쓰는 최소 최근 체결량 (주). */
    public static final long MIN_RECENT_VOLUME = 20;

    /** 최근 체결 구간 길이. */
    public static final Duration RECENT_WINDOW = Duration.ofMinutes(15);

    private static final long TICK = 100;

    private LiquidityBotReferencePrice() {
    }

    /**
     * 호가 산정 기준 가격을 선택한다.
     *
     * @param recentQuantity 최근 15분 체결 수량 합계 (주)
     * @param recentAmount 최근 15분 체결 금액 합계 (원)
     * @param previousReference 직전 호가 산정 기준 가격 (원)
     * @return 100원 단위로 반올림한 기준 가격 (원)
     */
    public static long select(long recentQuantity, long recentAmount, long previousReference) {
        if (recentQuantity >= MIN_RECENT_VOLUME) {
            return roundToTick(recentAmount, recentQuantity);
        }
        return roundToTick(previousReference, 1);
    }

    /**
     * 거래일 전환 시 주문의 호가 산정 기준 가격. 해당 거래일 기준가를 100원 단위로 반올림한다.
     *
     * @param basePrice 해당 거래일 기준가 (원)
     * @return 100원 단위로 반올림한 기준 가격 (원)
     */
    public static long ofBasePrice(long basePrice) {
        return roundToTick(basePrice, 1);
    }

    /**
     * 금액 ÷ 수량을 100원 단위로 반올림한다 (50원은 올림). 정수 연산만 쓴다.
     *
     * @param amount 금액 (원)
     * @param quantity 수량 (1 이상)
     * @return 반올림한 가격 (원)
     */
    static long roundToTick(long amount, long quantity) {
        return (amount + TICK / 2 * quantity) / (TICK * quantity) * TICK;
    }
}
