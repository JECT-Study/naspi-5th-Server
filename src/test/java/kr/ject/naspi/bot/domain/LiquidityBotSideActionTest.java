package kr.ject.naspi.bot.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import kr.ject.naspi.bot.domain.LiquidityBotSideAction.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotSideActionTest {

    private static LiquidityBotOpenOrder open(long id, long price, long remaining) {
        return new LiquidityBotOpenOrder(id, price, remaining);
    }

    @Test
    @DisplayName("가격과 미체결 잔량이 새 가격·목표 수량과 모두 같으면 기존 주문을 유지한다")
    void keepsWhenPriceAndRemainingMatch() {
        LiquidityBotSideAction action = LiquidityBotSideAction.decide(
                List.of(open(1, 9_900, 50)), 9_900, 50);

        assertThat(action.kind()).isEqualTo(Kind.KEEP);
        assertThat(action.cancelOrderIds()).isEmpty();
        assertThat(action.submits()).isFalse();
    }

    @Test
    @DisplayName("가격이 새 가격과 다르면 기존 잔량을 취소하고 새 목표로 교체한다")
    void replacesWhenPriceDiffers() {
        LiquidityBotSideAction action = LiquidityBotSideAction.decide(
                List.of(open(1, 9_900, 50)), 10_000, 50);

        assertThat(action.kind()).isEqualTo(Kind.REPLACE);
        assertThat(action.cancelOrderIds()).containsExactly(1L);
        assertThat(action.submits()).isTrue();
    }

    @Test
    @DisplayName("미체결 잔량이 목표 수량과 다르면 기존 잔량을 취소하고 교체한다")
    void replacesWhenRemainingDiffers() {
        assertThat(LiquidityBotSideAction.decide(List.of(open(1, 9_900, 15)), 9_900, 50).kind())
                .isEqualTo(Kind.REPLACE);
        assertThat(LiquidityBotSideAction.decide(List.of(open(1, 9_900, 51)), 9_900, 50).kind())
                .isEqualTo(Kind.REPLACE);
        assertThat(LiquidityBotSideAction.decide(List.of(open(1, 9_900, 49)), 9_900, 50).kind())
                .isEqualTo(Kind.REPLACE);
    }

    @Test
    @DisplayName("주문이 없고 목표 수량이 1주 이상이면 신규 주문을 제출한다")
    void placesWhenNoOrderAndTargetPositive() {
        LiquidityBotSideAction action = LiquidityBotSideAction.decide(List.of(), 9_900, 1);

        assertThat(action.kind()).isEqualTo(Kind.PLACE);
        assertThat(action.cancelOrderIds()).isEmpty();
        assertThat(action.submits()).isTrue();
    }

    @Test
    @DisplayName("목표 수량이 0주이면 기존 잔량을 취소하고 제출을 보류한다")
    void cancelsAndHoldsWhenTargetZero() {
        LiquidityBotSideAction action = LiquidityBotSideAction.decide(
                List.of(open(7, 9_900, 10)), 9_900, 0);

        assertThat(action.kind()).isEqualTo(Kind.CANCEL_AND_HOLD);
        assertThat(action.cancelOrderIds()).containsExactly(7L);
        assertThat(action.submits()).isFalse();
    }

    @Test
    @DisplayName("주문이 없고 목표 수량이 0주이면 아무것도 하지 않는다")
    void nothingWhenNoOrderAndTargetZero() {
        LiquidityBotSideAction action = LiquidityBotSideAction.decide(List.of(), 9_900, 0);

        assertThat(action.kind()).isEqualTo(Kind.NONE);
        assertThat(action.cancelOrderIds()).isEmpty();
        assertThat(action.submits()).isFalse();
    }

    @Test
    @DisplayName("한 방향의 대기 주문은 최대 1건만 관리하므로 2건 이상이면 모두 취소 후 교체한다")
    void cancelsAllWhenMoreThanOne() {
        List<LiquidityBotOpenOrder> open = List.of(open(1, 9_900, 50), open(2, 9_900, 50));

        LiquidityBotSideAction replace = LiquidityBotSideAction.decide(open, 9_900, 50);
        LiquidityBotSideAction hold = LiquidityBotSideAction.decide(open, 9_900, 0);

        assertThat(replace.kind()).isEqualTo(Kind.REPLACE);
        assertThat(replace.cancelOrderIds()).containsExactly(1L, 2L);
        assertThat(hold.kind()).isEqualTo(Kind.CANCEL_AND_HOLD);
        assertThat(hold.cancelOrderIds()).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("목표 수량이 음수이거나 가격이 1원 미만이면 거절한다")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> LiquidityBotSideAction.decide(List.of(), 9_900, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LiquidityBotSideAction.decide(List.of(), 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
