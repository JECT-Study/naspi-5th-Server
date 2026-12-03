package kr.ject.naspi.bot.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotQuoteTest {

    @Test
    @DisplayName("리그 시작 초기 주문의 호가 산정 기준 가격은 시초가 10,000원이고 매수 9,900원, 매도 10,100원이다")
    void opening() {
        LiquidityBotQuote quote = LiquidityBotQuote.opening();

        assertThat(quote.referencePrice()).isEqualTo(10_000);
        assertThat(quote.bidPrice()).isEqualTo(9_900);
        assertThat(quote.askPrice()).isEqualTo(10_100);
        assertThat(LiquidityBotQuote.TARGET_QUANTITY).isEqualTo(50);
    }

    @Test
    @DisplayName("가격 차는 기준 가격 × 1%의 100원 미만 절사값과 100원 중 큰 값이다")
    void gapIsAtLeast100() {
        assertGap(9_900, 100);
        assertGap(10_000, 100);
        assertGap(19_900, 100);
        assertGap(20_000, 200);
        assertGap(25_500, 200);
    }

    private void assertGap(long reference, long gap) {
        LiquidityBotQuote quote = LiquidityBotQuote.around(reference);
        assertThat(quote.bidPrice()).isEqualTo(reference - gap);
        assertThat(quote.askPrice()).isEqualTo(reference + gap);
    }
}
