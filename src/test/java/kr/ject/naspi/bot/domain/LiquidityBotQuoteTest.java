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

    @Test
    @DisplayName("매도 가격이 상한가를 넘으면 상한가를 적용한다")
    void clampsToUpperLimit() {
        LiquidityBotQuote quote = LiquidityBotQuote.around(13_000).within(7_000, 13_000);

        assertThat(quote.askPrice()).isEqualTo(13_000);
        assertThat(quote.bidPrice()).isEqualTo(12_900);
    }

    @Test
    @DisplayName("매수 가격이 하한가보다 낮으면 하한가를 적용한다")
    void clampsToLowerLimit() {
        LiquidityBotQuote quote = LiquidityBotQuote.around(7_000).within(7_000, 13_000);

        assertThat(quote.bidPrice()).isEqualTo(7_000);
        assertThat(quote.askPrice()).isEqualTo(7_100);
    }

    @Test
    @DisplayName("상·하한가 범위 안의 호가는 그대로 두고 기준 가격은 보정하지 않는다")
    void keepsPricesInsideLimit() {
        LiquidityBotQuote quote = LiquidityBotQuote.around(10_000).within(7_000, 13_000);

        assertThat(quote).isEqualTo(new LiquidityBotQuote(10_000, 9_900, 10_100));
        assertThat(LiquidityBotQuote.around(13_000).within(7_000, 13_000).referencePrice())
                .isEqualTo(13_000);
    }

    private void assertGap(long reference, long gap) {
        LiquidityBotQuote quote = LiquidityBotQuote.around(reference);
        assertThat(quote.bidPrice()).isEqualTo(reference - gap);
        assertThat(quote.askPrice()).isEqualTo(reference + gap);
    }
}
