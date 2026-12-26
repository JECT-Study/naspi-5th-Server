package kr.ject.naspi.bot.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotTargetTest {

    @Test
    @DisplayName("목표 잔량은 종목별 매수·매도 각각 50주다")
    void targetIs50() {
        assertThat(LiquidityBotTarget.TARGET_QUANTITY).isEqualTo(50);
    }

    @Test
    @DisplayName("보유 현금 1,000,000원, 상장 종목 5개, 매수 9,900원이면 종목별 매수 예산 180,000원으로 18주를 산다")
    void policyExample() {
        LiquidityBotTarget target = LiquidityBotTarget.of(1_000_000, 30, 5, 9_900);

        assertThat(target.buyQuantity()).isEqualTo(18);
        assertThat(target.buyQuantity() * 9_900).isEqualTo(178_200);
    }

    @Test
    @DisplayName("매도 목표 수량은 50주와 해당 종목 전체 보유 수량 중 작은 값이다")
    void sellTargetIsHoldingCappedAt50() {
        assertThat(LiquidityBotTarget.of(0, 30, 5, 10_000).sellQuantity()).isEqualTo(30);
        assertThat(LiquidityBotTarget.of(0, 50, 5, 10_000).sellQuantity()).isEqualTo(50);
        assertThat(LiquidityBotTarget.of(0, 51, 5, 10_000).sellQuantity()).isEqualTo(50);
        assertThat(LiquidityBotTarget.of(0, 0, 5, 10_000).sellQuantity()).isZero();
    }

    @Test
    @DisplayName("매수 목표 수량은 예산으로 더 살 수 있어도 50주를 넘지 않는다")
    void buyTargetCappedAt50() {
        assertThat(LiquidityBotTarget.of(75_000_000, 250, 5, 9_900).buyQuantity()).isEqualTo(50);
    }

    @Test
    @DisplayName("종목별 매수 예산 ÷ 최종 매수 가격은 소수점 이하를 절사한다")
    void budgetFloorBoundary() {
        assertThat(LiquidityBotTarget.of(55_000, 0, 5, 9_900).buyQuantity()).isEqualTo(1);
        assertThat(LiquidityBotTarget.of(54_999, 0, 5, 9_900).buyQuantity()).isZero();
    }

    @Test
    @DisplayName("매수 목표 수량은 상·하한가 보정 후 최종 매수 가격으로 계산한다")
    void usesFinalClampedBidPrice() {
        LiquidityBotQuote raw = LiquidityBotQuote.around(10_000);
        LiquidityBotQuote clamped = raw.within(9_950, 10_500);

        assertThat(raw.bidPrice()).isEqualTo(9_900);
        assertThat(clamped.bidPrice()).isEqualTo(9_950);
        // 예산 99,405원(현금 1,104,500 x 0.9 / 10종목)
        assertThat(LiquidityBotTarget.of(1_104_500, 0, 10, raw.bidPrice()).buyQuantity())
                .isEqualTo(10);
        assertThat(LiquidityBotTarget.of(1_104_500, 0, 10, clamped.bidPrice()).buyQuantity())
                .isEqualTo(9);
    }

    @Test
    @DisplayName("목표 산정 시 기존 주문에 예약된 현금·주식도 전체 보유 자산에 포함하되 중복 합산하지 않는다")
    void reservedAssetsCountedOnce() {
        // 예수금 1,000,000원은 예약 500,000원을 이미 포함한다. 1,500,000원 기준(27주)이 아니다.
        LiquidityBotTarget target = LiquidityBotTarget.of(1_000_000, 30, 5, 9_900);

        assertThat(target.buyQuantity()).isEqualTo(18);
        assertThat(target.sellQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("전액이 기존 주문에 예약되어 있어도 자산 소진으로 보지 않고 목표를 계산한다")
    void allReservedIsNotExhausted() {
        // 주문 가능 자산은 0이지만 목표 산정은 전체 보유 자산 기준이다.
        LiquidityBotTarget target = LiquidityBotTarget.of(1_000_000, 30, 5, 9_900);

        assertThat(target.buyQuantity()).isPositive();
        assertThat(target.sellQuantity()).isPositive();
        assertThat(LiquidityBotTarget.submittableBuyQuantity(target.buyQuantity(), 0, 9_900))
                .isZero();
    }

    @Test
    @DisplayName("접수 직전 사용 가능 자산이 부족하면 목표보다 적게 접수한다")
    void submittableShrinks() {
        assertThat(LiquidityBotTarget.submittableBuyQuantity(18, 100_000, 9_900)).isEqualTo(10);
        assertThat(LiquidityBotTarget.submittableSellQuantity(30, 12)).isEqualTo(12);
        assertThat(LiquidityBotTarget.submittableBuyQuantity(18, 1_000_000, 9_900)).isEqualTo(18);
    }

    @Test
    @DisplayName("접수 가능한 수량이 0주이면 보류한다")
    void submittableZero() {
        assertThat(LiquidityBotTarget.submittableBuyQuantity(18, 9_899, 9_900)).isZero();
        assertThat(LiquidityBotTarget.submittableSellQuantity(30, 0)).isZero();
    }

    @Test
    @DisplayName("잘못된 입력은 거절한다")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> LiquidityBotTarget.of(-1, 0, 5, 9_900))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LiquidityBotTarget.of(0, 0, 0, 9_900))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LiquidityBotTarget.of(0, 0, 5, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
