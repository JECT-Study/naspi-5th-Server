package kr.ject.naspi.bot.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotReferencePriceTest {

    @Test
    @DisplayName("최근 15분 체결량이 20주 이상이면 그 구간 VWAP를 기준 가격으로 쓴다")
    void vwapWhenRecentVolumeAtLeast20() {
        assertThat(LiquidityBotReferencePrice.select(20, 20 * 12_000, 10_500))
                .isEqualTo(12_000);
        assertThat(LiquidityBotReferencePrice.select(30,
                10 * 12_000 + 20 * 12_300, 10_500)).isEqualTo(12_200);
    }

    @Test
    @DisplayName("최근 15분 체결량이 20주 미만이면 직전 호가 산정 기준 가격을 쓴다")
    void previousWhenRecentVolumeBelow20() {
        assertThat(LiquidityBotReferencePrice.select(19, 19 * 12_000, 10_500))
                .isEqualTo(10_500);
        assertThat(LiquidityBotReferencePrice.select(0, 0, 10_500))
                .isEqualTo(10_500);
    }

    @Test
    @DisplayName("선택한 기준 가격은 100원 단위로 반올림하고 50원은 올린다")
    void roundsToTickHalfUp() {
        assertThat(LiquidityBotReferencePrice.roundToTick(10_049 * 3 + 2, 3)).isEqualTo(10_000);
        assertThat(LiquidityBotReferencePrice.roundToTick(10_000 + 10_100, 2)).isEqualTo(10_100);
        assertThat(LiquidityBotReferencePrice.roundToTick(10_000 * 19 + 10_100, 20))
                .isEqualTo(10_000);
        assertThat(LiquidityBotReferencePrice.roundToTick(10_149, 1)).isEqualTo(10_100);
    }

    @Test
    @DisplayName("거래일 전환 시 호가 산정 기준 가격은 해당 거래일 기준가를 100원 단위로 반올림한 값이다")
    void basePriceOnTradingDayChange() {
        assertThat(LiquidityBotReferencePrice.ofBasePrice(12_000)).isEqualTo(12_000);
        assertThat(LiquidityBotReferencePrice.ofBasePrice(12_050)).isEqualTo(12_100);
        assertThat(LiquidityBotReferencePrice.ofBasePrice(12_049)).isEqualTo(12_000);
    }
}
