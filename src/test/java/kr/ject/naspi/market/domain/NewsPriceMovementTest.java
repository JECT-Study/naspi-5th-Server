package kr.ject.naspi.market.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class NewsPriceMovementTest {

    @ParameterizedTest
    @CsvSource({
        "1, 103000, 97000", "33, 103000, 97000",
        "34, 107000, 93000", "66, 107000, 93000",
        "67, 112000, 88000", "99, 112000, 88000"})
    @DisplayName("강도 1~33은 3%, 34~66은 7%, 67~99는 12%를 호재면 올리고 악재면 내린다")
    void rateByStrength(int strength, long positive, long negative) {
        NewsPriceMovement movement = NewsPriceMovement.of(strength);

        assertThat(movement.apply(100_000, true)).isEqualTo(positive);
        assertThat(movement.apply(100_000, false)).isEqualTo(negative);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 100})
    @DisplayName("강도가 1~99가 아니면 변동률을 정할 수 없다")
    void strengthOutOfRange(int strength) {
        assertThatThrownBy(() -> NewsPriceMovement.of(strength))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "12300, 12600, 12000",  // 369원 → 300원
        "3400, 3500, 3300",     // 102원 → 100원
        "3300, 3400, 3200",     // 99원 → 최소 100원
        "200, 300, 100"})
    @DisplayName("변동 금액은 100원 미만을 절사하고, 계산한 금액이 100원 미만이면 100원을 적용한다")
    void truncatesAndKeepsMinimum(long price, long positive, long negative) {
        assertThat(NewsPriceMovement.WEAK.apply(price, true)).isEqualTo(positive);
        assertThat(NewsPriceMovement.WEAK.apply(price, false)).isEqualTo(negative);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 50, 99})
    @DisplayName("현재가가 최저 주가 100원이면 악재가 발행되어도 100원을 유지하고, 호재면 오른다")
    void floorPrice(int strength) {
        assertThat(NewsPriceMovement.of(strength).apply(100, false)).isEqualTo(100);
        assertThat(NewsPriceMovement.of(strength).apply(100, true)).isEqualTo(200);
    }
}
