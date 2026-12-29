package kr.ject.naspi.market.domain;

import java.util.Arrays;

/**
 * 뉴스 1건에 따른 주가 변동 계산 (docs/policies/v1/domain/market.md "주가 변동").
 *
 * <p>강도로 정해지는 변동률을 반영 직전 현재가에 곱해 100원 미만을 절사한 금액만큼 호재면 올리고 악재면 내린다.
 * 변동 금액은 최소 100원이고 주가는 100원 아래로 내려가지 않는다.
 */
public enum NewsPriceMovement {

    /** 약 (강도 1~33). */
    WEAK(33, 3),

    /** 중 (강도 34~66). */
    MEDIUM(66, 7),

    /** 강 (강도 67~99). */
    STRONG(99, 12);

    /** 주가 단위이자 최소 변동 금액, 최저 주가 (원). */
    public static final long PRICE_UNIT = 100;

    private static final int MIN_STRENGTH = 1;

    private final int maxStrength;
    private final int ratePercent;

    NewsPriceMovement(int maxStrength, int ratePercent) {
        this.maxStrength = maxStrength;
        this.ratePercent = ratePercent;
    }

    /**
     * 강도에 해당하는 변동 단계를 찾는다.
     *
     * @param strength 호재·악재 강도 (1~99%)
     * @return 변동 단계
     * @throws IllegalArgumentException 강도가 1~99가 아닌 경우
     */
    public static NewsPriceMovement of(int strength) {
        return Arrays.stream(values())
                .filter(movement -> strength >= MIN_STRENGTH && strength <= movement.maxStrength)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "호재·악재 강도는 1~99이어야 합니다: " + strength));
    }

    /**
     * 변경 후 현재가를 계산한다.
     *
     * @param currentPrice 반영 직전 현재가 (원)
     * @param positive 호재면 true, 악재면 false
     * @return 변경 후 현재가 (원, 100원 이상)
     */
    public long apply(long currentPrice, boolean positive) {
        long raw = Math.multiplyExact(currentPrice, ratePercent) / 100;
        long amount = Math.max(raw / PRICE_UNIT * PRICE_UNIT, PRICE_UNIT);
        return positive
                ? Math.addExact(currentPrice, amount)
                : Math.max(currentPrice - amount, PRICE_UNIT);
    }
}
