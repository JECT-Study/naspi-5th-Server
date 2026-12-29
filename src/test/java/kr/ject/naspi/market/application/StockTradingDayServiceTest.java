package kr.ject.naspi.market.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.Map;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.domain.StockPriceChange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@DataJpaTest
@Import({StockTradingDayService.class, StockExecutionService.class})
class StockTradingDayServiceTest {

    private static final long LEAGUE_ID = 1L;

    @Autowired
    private StockTradingDayService service;

    @Autowired
    private StockExecutionService executionService;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("직전 거래일 종가가 새 거래일 기준가가 된다")
    void closeAndApplyNewBase() {
        long stockId = openedStock();
        entityManager.find(Stock.class, stockId).changePrice(11_000);
        executionService.applyExecution(LEAGUE_ID, stockId, 1, 3);

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(11_000);
        StockDailyPrice next = day(stockId, 2);
        assertThat(next.getBasePrice()).isEqualTo(11_000);
        assertThat(next.getClosePrice()).isNull();
        assertThat(entityManager.find(Stock.class, stockId).getCurrentPrice())
                .isEqualTo(11_000);
    }

    @Test
    @DisplayName("뉴스가 없으면 현재가가 그대로라 종가와 다음 기준가도 같다")
    void noVolumeKeepsBase() {
        long stockId = openedStock();

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(10_000);
        assertThat(day(stockId, 2).getBasePrice()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("거래일 전환 시 확정한 종목별 종가를 돌려주며, 종가는 거래량과 관계없이 현재가다")
    void changeTradingDayReturnsCloses() {
        long traded = openedStock(1, 10L, "가나다");
        long untraded = openedStock(1, 11L, "라마바");
        entityManager.find(Stock.class, traded).changePrice(12_300);
        entityManager.find(Stock.class, untraded).changePrice(9_700);
        executionService.applyExecution(LEAGUE_ID, traded, 1, 2);

        Map<Long, Long> closes = service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(closes).containsExactlyInAnyOrderEntriesOf(Map.of(
                traded, 12_300L,
                untraded, 9_700L));
    }

    @Test
    @DisplayName("09:00 이후 전환 처리 전에 발행된 뉴스는 직전 거래일 종가에 섞이지 않고 새 거래일의 변동으로 남는다")
    void newsBeforeChangeBelongsToNewDay() {
        long stockId = openedStock();
        applyNews(stockId, 1, 1, 11_000);
        applyNews(stockId, 2, 2, 12_000);
        applyNews(stockId, 3, 2, 13_000);

        Map<Long, Long> closes = service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(closes).containsExactly(Map.entry(stockId, 11_000L));
        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(11_000);
        assertThat(day(stockId, 2).getBasePrice()).isEqualTo(11_000);
        assertThat(entityManager.find(Stock.class, stockId).getCurrentPrice())
                .isEqualTo(13_000);
    }

    @Test
    @DisplayName("밀린 전환을 이어서 처리해도 거래일마다 그 거래일의 마지막 가격이 종가가 된다")
    void closesEachMissedDay() {
        long stockId = openedStock();
        applyNews(stockId, 1, 1, 11_000);
        applyNews(stockId, 2, 3, 12_000);

        service.changeTradingDay(LEAGUE_ID, 1);
        service.changeTradingDay(LEAGUE_ID, 2);
        service.changeTradingDay(LEAGUE_ID, 3);

        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(11_000);
        assertThat(day(stockId, 2).getClosePrice()).isEqualTo(11_000);
        assertThat(day(stockId, 3).getClosePrice()).isEqualTo(12_000);
    }

    /** 뉴스 1건이 주가를 바꾼 상태를 만든다. */
    private void applyNews(long stockId, long newsId, int tradingDay, long price) {
        Stock stock = entityManager.find(Stock.class, stockId);
        final long before = stock.getCurrentPrice();
        stock.changePrice(price);
        entityManager.persist(StockPriceChange.record(stock, newsId, tradingDay, before,
                LocalDateTime.of(2026, 11, 14 + tradingDay, 9, 0)));
    }

    @Test
    @DisplayName("새 거래일 거래량은 0부터 시작한다")
    void resetsVolume() {
        long stockId = openedStock();
        entityManager.find(Stock.class, stockId).changePrice(10_500);
        executionService.applyExecution(LEAGUE_ID, stockId, 1, 7);

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getVolume()).isEqualTo(7);
        assertThat(day(stockId, 2).getVolume()).isZero();
    }

    @Test
    @DisplayName("마감하는 거래일의 시세 행이 없으면 전환할 수 없다")
    void rejectsMissingRow() {
        Stock stock = Stock.list(LEAGUE_ID, 10L, StockName.of("가나다"),
                StockDescription.of("소개"), 10);
        stock.open();
        entityManager.persistAndFlush(stock);

        assertThatThrownBy(() -> service.changeTradingDay(LEAGUE_ID, 1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("리그 종료 시 7일차 종가는 종료 시점의 현재가로 확정되고 다음 거래일 시세는 만들지 않는다")
    void closeLastTradingDay() {
        long stockId = openedStock(7);
        entityManager.find(Stock.class, stockId).changePrice(11_000);
        executionService.applyExecution(LEAGUE_ID, stockId, 7, 3);

        service.closeLastTradingDay(LEAGUE_ID, 7);

        assertThat(day(stockId, 7).getClosePrice()).isEqualTo(11_000);
        assertThat(rowCount(stockId)).isEqualTo(1);
    }

    @Test
    @DisplayName("7일차 거래량이 0이어도 종가는 종료 시점의 현재가다")
    void closeLastTradingDayNoVolume() {
        long stockId = openedStock(7);
        entityManager.find(Stock.class, stockId).changePrice(12_000);
        entityManager.flush();

        service.closeLastTradingDay(LEAGUE_ID, 7);

        assertThat(day(stockId, 7).getClosePrice()).isEqualTo(12_000);
    }

    @Test
    @DisplayName("마지막 거래일 시세 행이 없으면 종가를 확정할 수 없다")
    void closeLastTradingDayRejectsMissingRow() {
        openedStock(6);

        assertThatThrownBy(() -> service.closeLastTradingDay(LEAGUE_ID, 7))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("전환 트랜잭션 밖에서는 호출할 수 없다")
    void requiresTransaction() {
        assertThatThrownBy(() -> service.changeTradingDay(LEAGUE_ID, 1))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    /** 같은 리그 종목끼리 색이 겹치지 않도록 1~10을 차례로 쓴다. */
    private int colorSeq;

    private int nextColor() {
        return colorSeq++ % 10 + 1;
    }

    private long openedStock() {
        return openedStock(1);
    }

    private long openedStock(int tradingDay) {
        return openedStock(tradingDay, 10L, "가나다");
    }

    private long openedStock(int tradingDay, long listerPlayerId, String name) {
        Stock stock = Stock.list(LEAGUE_ID, listerPlayerId, StockName.of(name),
                StockDescription.of("소개"), nextColor());
        stock.open();
        stock.changePrice(10_000);
        long stockId = entityManager.persistAndGetId(stock, Long.class);
        entityManager.persist(StockDailyPrice.open(LEAGUE_ID, stockId, tradingDay, 10_000));
        entityManager.flush();
        return stockId;
    }

    private long rowCount(long stockId) {
        entityManager.flush();
        return entityManager.getEntityManager().createQuery(
                        "select count(d) from StockDailyPrice d where d.stockId = :s", Long.class)
                .setParameter("s", stockId).getSingleResult();
    }

    private StockDailyPrice day(long stockId, int tradingDay) {
        entityManager.flush();
        return entityManager.getEntityManager().createQuery(
                        "select d from StockDailyPrice d where d.stockId = :s "
                                + "and d.tradingDay = :t", StockDailyPrice.class)
                .setParameter("s", stockId).setParameter("t", tradingDay).getSingleResult();
    }
}
