package kr.ject.naspi.market.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockTest {

    private static Stock newStock() {
        return Stock.list(1L, 10L, StockName.of("나스피"), StockDescription.of("소개"), 1);
    }

    @Test
    @DisplayName("상장 시점에는 현재가가 없고, 거래가 열리면 현재가는 시초가 100,000원이다")
    void openSetsOpeningPrice() {
        Stock stock = newStock();
        assertThat(stock.getCurrentPrice()).isNull();

        stock.open();

        assertThat(stock.getCurrentPrice()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("이미 거래가 열린 종목은 다시 열 수 없다")
    void cannotOpenTwice() {
        Stock stock = newStock();
        stock.open();

        assertThatThrownBy(stock::open).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("현재가는 뉴스가 반영될 때마다 새 가격으로 바뀐다")
    void changePriceUpdatesCurrentPrice() {
        Stock stock = newStock();
        stock.open();

        stock.changePrice(10_500L);
        assertThat(stock.getCurrentPrice()).isEqualTo(10_500L);

        stock.changePrice(9_800L);
        assertThat(stock.getCurrentPrice()).isEqualTo(9_800L);
    }

    @Test
    @DisplayName("거래가 열리지 않은 종목에는 새 가격을 반영할 수 없다")
    void changePriceRejectsUnopenedStock() {
        Stock stock = newStock();

        assertThatThrownBy(() -> stock.changePrice(10_000L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(stock.getCurrentPrice()).isNull();
    }

    @Test
    @DisplayName("현재가는 0보다 커야 한다")
    void changePriceRejectsNonPositivePrice() {
        Stock stock = newStock();
        stock.open();

        assertThatThrownBy(() -> stock.changePrice(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stock.changePrice(-100L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(stock.getCurrentPrice()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("종목 색 번호는 1~10만 허용한다")
    void listColorOutOfRange() {
        assertThatThrownBy(() -> listWithColor(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> listWithColor(11)).isInstanceOf(IllegalArgumentException.class);

        assertThat(listWithColor(1).getColor()).isEqualTo(1);
        assertThat(listWithColor(10).getColor()).isEqualTo(10);
    }

    private static Stock listWithColor(int color) {
        return Stock.list(1L, 10L, StockName.of("나스피"), StockDescription.of("소개"), color);
    }
}
