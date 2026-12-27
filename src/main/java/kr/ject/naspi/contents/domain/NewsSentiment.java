package kr.ject.naspi.contents.domain;

/**
 * 뉴스의 호재·악재 구분.
 */
public enum NewsSentiment {

    /** 호재: 기대, 성과, 진전 중심의 해석. */
    POSITIVE,

    /** 악재: 우려, 차질, 불확실성 중심의 해석. */
    NEGATIVE;

    /** 호재·악재 강도 최솟값 (%). */
    public static final int MIN_PERCENT = 0;

    /** 호재·악재 강도 최댓값 (%). */
    public static final int MAX_PERCENT = 100;

    /**
     * 호재·악재 강도가 있고 0~100 범위인지 검증한다.
     *
     * @throws IllegalArgumentException 값이 없거나 범위를 벗어난 경우
     */
    static void requirePercent(Integer percent) {
        if (percent == null || percent < MIN_PERCENT || percent > MAX_PERCENT) {
            throw new IllegalArgumentException(
                    "호재·악재 강도는 %d~%d이어야 합니다: %s".formatted(MIN_PERCENT, MAX_PERCENT, percent));
        }
    }
}
