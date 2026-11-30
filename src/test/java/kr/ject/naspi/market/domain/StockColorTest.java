package kr.ject.naspi.market.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.IntUnaryOperator;
import java.util.random.RandomGenerator;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockColorTest {

    @Test
    @DisplayName("앞서 상장한 종목에 배정된 색을 제외한 나머지 1~10 중에서 배정한다")
    void pickUnusedExcludesUsed() {
        List<Integer> oneToNine = IntStream.rangeClosed(1, 9).boxed().toList();

        assertThat(StockColor.pickUnused(oneToNine, new Random())).isEqualTo(10);
        assertThat(StockColor.pickUnused(List.of(), pick(bound -> 0))).isEqualTo(1);
        assertThat(StockColor.pickUnused(List.of(), pick(bound -> bound - 1))).isEqualTo(10);
        assertThat(StockColor.pickUnused(List.of(1, 2), pick(bound -> 0))).isEqualTo(3);
        for (int i = 0; i < 100; i++) {
            assertThat(StockColor.pickUnused(List.of(2, 4, 6, 8, 10), new Random()))
                    .isIn(1, 3, 5, 7, 9);
        }
    }

    @Test
    @DisplayName("색이 없는 기존 종목은 사용 중인 색으로 보지 않는다")
    void pickUnusedIgnoresNull() {
        List<Integer> used = Arrays.asList(null, 3);

        assertThat(StockColor.pickUnused(used, pick(bound -> 0))).isEqualTo(1);
        assertThat(StockColor.pickUnused(used, pick(bound -> 2))).isEqualTo(4);
        assertThat(StockColor.pickUnused(used, pick(bound -> bound - 1))).isEqualTo(10);
    }

    @Test
    @DisplayName("10개 색을 모두 쓰면 더 배정할 수 없다")
    void pickUnusedNoColorLeft() {
        List<Integer> all = IntStream.rangeClosed(1, 10).boxed().toList();

        assertThatThrownBy(() -> StockColor.pickUnused(all, new Random()))
                .isInstanceOf(IllegalStateException.class);
    }

    /** {@code nextInt(bound)}가 정해진 값을 돌려주는 난수 생성기. */
    private static RandomGenerator pick(IntUnaryOperator index) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                throw new UnsupportedOperationException();
            }

            @Override
            public int nextInt(int bound) {
                return index.applyAsInt(bound);
            }
        };
    }
}
