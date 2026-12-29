package kr.ject.naspi.market.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.domain.StockPriceChange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@DataJpaTest
@Import(NewsPriceService.class)
class NewsPriceServiceTest {

    private static final long LEAGUE_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 10, 0);

    @Autowired
    private NewsPriceService service;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("뉴스를 발행 순서대로 1건씩 반영하고, 하루 변동폭 제한 없이 변경 전후 가격을 기록한다")
    void appliesEachNewsInOrder() {
        long stockId = stock(true);

        for (int newsId = 1; newsId <= 4; newsId++) {
            service.applyNews(news(stockId, newsId, newsId < 4, 99));
        }
        entityManager.flush();
        entityManager.clear();

        assertThat(currentPrice(stockId)).isEqualTo(123_600);
        assertThat(changes(stockId))
                .extracting(StockPriceChange::getNewsId, StockPriceChange::getPriceBefore,
                        StockPriceChange::getPriceAfter)
                .containsExactly(tuple(1L, 100_000L, 112_000L), tuple(2L, 112_000L, 125_400L),
                        tuple(3L, 125_400L, 140_400L), tuple(4L, 140_400L, 123_600L));
        assertThat(changes(stockId)).allSatisfy(change -> {
            assertThat(change.getLeagueId()).isEqualTo(LEAGUE_ID);
            assertThat(change.getTradingDay()).isEqualTo(2);
            assertThat(change.getChangedAt()).isEqualTo(NOW);
        });
    }

    @Test
    @DisplayName("최저 주가라 가격이 그대로여도 반영한 뉴스를 기록한다")
    void recordsUnchangedPrice() {
        long stockId = stock(true);
        entityManager.find(Stock.class, stockId).changePrice(100);

        service.applyNews(news(stockId, 1, false, 99));

        assertThat(currentPrice(stockId)).isEqualTo(100);
        assertThat(changes(stockId)).hasSize(1);
    }

    @Test
    @DisplayName("같은 뉴스는 두 번 반영할 수 없다")
    void rejectsSameNewsTwice() {
        long stockId = stock(true);
        service.applyNews(news(stockId, 1, true, 50));

        assertThatThrownBy(() -> service.applyNews(news(stockId, 1, true, 50)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("다른 리그의 종목이나 거래가 열리지 않은 종목에는 반영할 수 없다")
    void rejectsInvalidStock() {
        long unopened = stock(false);

        assertThatThrownBy(() -> service.applyNews(news(unopened, 1, true, 50)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.applyNews(
                new PublishedNews(LEAGUE_ID + 1, unopened, 1, true, 50, 2, NOW)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("뉴스 발행 트랜잭션 밖에서는 주가를 바꿀 수 없다")
    void requiresTransaction() {
        assertThatThrownBy(() -> service.applyNews(news(1, 1, true, 50)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private static PublishedNews news(long stockId, long newsId, boolean positive, int strength) {
        return new PublishedNews(LEAGUE_ID, stockId, newsId, positive, strength, 2, NOW);
    }

    private long stock(boolean opened) {
        Stock stock = Stock.list(LEAGUE_ID, 10L, StockName.of("가나다"),
                StockDescription.of("소개"), 1);
        if (opened) {
            stock.open();
        }
        return entityManager.persistAndGetId(stock, Long.class);
    }

    private long currentPrice(long stockId) {
        return entityManager.find(Stock.class, stockId).getCurrentPrice();
    }

    private List<StockPriceChange> changes(long stockId) {
        return entityManager.getEntityManager().createQuery(
                        "select c from StockPriceChange c where c.stockId = :s order by c.id",
                        StockPriceChange.class)
                .setParameter("s", stockId).getResultList();
    }
}
