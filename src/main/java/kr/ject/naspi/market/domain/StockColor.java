package kr.ject.naspi.market.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * 종목 프로필 배경 색 번호(1~10). 번호와 실제 색의 매핑은 프론트가 맡는다.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "종목 상장"): 종목 상장 시 정해진 10개 색상 중 하나를 랜덤
 * 배정하며, 앞서 상장한 종목에 배정된 색상을 제외한 나머지 색상 중에서 고른다. 같은 리그 안에서 각 색상은 하나의
 * 종목에만 배정할 수 있다.
 */
public final class StockColor {

    /** 가장 작은 색 번호. */
    public static final int MIN = 1;

    /** 가장 큰 색 번호. */
    public static final int MAX = 10;

    private StockColor() {
    }

    /**
     * 사용 중인 색을 뺀 나머지 색 중 하나를 랜덤으로 고른다.
     *
     * @param usedColors 같은 리그에서 이미 쓰는 색 번호. {@code null} 원소(색 배정 전 기존 종목)는 무시한다
     * @param random 난수 생성기
     * @return 색 번호 (1~10)
     * @throws IllegalStateException 남은 색이 없는 경우. 리그 최대 인원이 10명이라 정상 흐름에서는 발생하지 않는다
     */
    public static int pickUnused(Collection<Integer> usedColors, RandomGenerator random) {
        Set<Integer> used = new HashSet<>();
        usedColors.stream().filter(Objects::nonNull).forEach(used::add);
        List<Integer> available = new ArrayList<>();
        for (int color = MIN; color <= MAX; color++) {
            if (!used.contains(color)) {
                available.add(color);
            }
        }
        if (available.isEmpty()) {
            throw new IllegalStateException("배정할 수 있는 종목 색이 없습니다: used=" + used);
        }
        return available.get(random.nextInt(available.size()));
    }

    /**
     * 색 번호가 1~10 범위인지 확인한다.
     *
     * @param color 색 번호
     * @throws IllegalArgumentException 범위를 벗어난 경우
     */
    static void validate(int color) {
        if (color < MIN || color > MAX) {
            throw new IllegalArgumentException(
                    "종목 색 번호는 " + MIN + "~" + MAX + " 사이여야 합니다: " + color);
        }
    }
}
