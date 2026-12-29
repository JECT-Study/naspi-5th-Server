package kr.ject.naspi.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HoldingTest {

    @Test
    @DisplayName("매수 체결은 보유 수량을 늘리고 매입 금액에 체결가 × 체결 수량을 더한다 (이동평균법)")
    void settleBuy() {
        Holding holding = holding(1_250);

        holding.settleBuy(12_000, 250);

        assertThat(holding.getQuantity()).isEqualTo(1_500);
        assertThat(holding.getPurchaseAmount()).isEqualTo(125_000_000 + 3_000_000);
    }

    @Test
    @DisplayName("매도는 보유 수량을 줄이고 매입 금액을 매도 후 수량 비율로 줄이며 원 미만은 절사한다")
    void sellTruncatesPurchaseAmount() {
        // 매입 금액 310,001원, 4주 → 1주 매도 → 310,001 × 3 ÷ 4 = 232,500.75 → 232,500원
        Holding holding = holding(3);
        holding.settleBuy(10_001, 1);

        holding.sell(1);

        assertThat(holding.getQuantity()).isEqualTo(3);
        assertThat(holding.getPurchaseAmount()).isEqualTo(232_500);
    }

    @Test
    @DisplayName("전량 매도하면 매입 금액은 0이 되고, 이후 매수는 0부터 다시 계산한다")
    void sellAllThenBuy() {
        Holding holding = holding(1_250);

        holding.sell(1_250);

        assertThat(holding.getQuantity()).isZero();
        assertThat(holding.getPurchaseAmount()).isZero();

        holding.settleBuy(8_000, 100);

        assertThat(holding.getPurchaseAmount()).isEqualTo(800_000);
    }

    @Test
    @DisplayName("현재가 매도는 보유 수량 이하일 때만 되고, 매입 금액은 매도 후 보유 비율로 줄며 전량 매도하면 0이다")
    void sell() {
        Holding holding = holding(3);

        assertThatThrownBy(() -> holding.sell(4))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_QUANTITY);
        holding.sell(1);
        assertThat(holding.getQuantity()).isEqualTo(2);
        assertThat(holding.getPurchaseAmount()).isEqualTo(200_000);

        holding.sell(2);
        assertThat(holding.getQuantity()).isZero();
        assertThat(holding.getPurchaseAmount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    @DisplayName("매도 수량은 양수여야 한다")
    void rejectNonPositive(long quantity) {
        Holding holding = holding(10);

        assertThatThrownBy(() -> holding.sell(quantity))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(holding.getQuantity()).isEqualTo(10);
    }

    private static Holding holding(long quantity) {
        return Holding.allocate(1L, 10L, 100L, quantity);
    }
}
