package kr.ject.naspi.market.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@DataJpaTest
@Import(FinalEvaluationPriceService.class)
class FinalEvaluationPriceServiceTest {

    private static final long LEAGUE_ID = 1L;

    @Autowired
    private FinalEvaluationPriceService service;

    @Autowired
    private TestEntityManager entityManager;

    private int sequence;

    @Test
    @DisplayName("종료 평가 가격은 종료 시점의 현재가이고, 뉴스가 없던 종목은 시초가 100,000원이다")
    void usesCurrentPrice() {
        Stock changed = openedStock(LEAGUE_ID);
        changed.changePrice(112_300);
        Stock unchanged = openedStock(LEAGUE_ID);
        openedStock(2L).changePrice(50_000);
        entityManager.flush();

        assertThat(service.getFinalEvaluationPrices(LEAGUE_ID)).containsExactly(
                Map.entry(changed.getId(), 112_300L), Map.entry(unchanged.getId(), 100_000L));
    }

    @Test
    @DisplayName("현재가가 없는 종목이 있으면 종료 평가 가격을 구할 수 없다")
    void rejectsStockWithoutPrice() {
        stock(LEAGUE_ID);

        assertThatThrownBy(() -> service.getFinalEvaluationPrices(LEAGUE_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    private Stock openedStock(long leagueId) {
        Stock stock = stock(leagueId);
        stock.open();
        return stock;
    }

    private Stock stock(long leagueId) {
        sequence++;
        return entityManager.persistAndFlush(Stock.list(leagueId, 9_000L + sequence,
                StockName.of("종목" + sequence), StockDescription.of("소개"), sequence));
    }
}
