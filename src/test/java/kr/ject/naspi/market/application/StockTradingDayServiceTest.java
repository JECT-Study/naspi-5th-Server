package kr.ject.naspi.market.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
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
    @DisplayName("직전 거래일 종가가 새 거래일 기준가가 되고 새 상·하한가가 적용된다")
    void closeAndApplyNewBase() {
        long stockId = openedStock();
        executionService.applyExecution(LEAGUE_ID, stockId, 1, 11_000, 3);

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(11_000);
        StockDailyPrice next = day(stockId, 2);
        assertThat(next.getBasePrice()).isEqualTo(11_000);
        assertThat(next.getLowerLimitPrice()).isEqualTo(7_700);
        assertThat(next.getUpperLimitPrice()).isEqualTo(14_300);
        assertThat(next.getClosePrice()).isNull();
        assertThat(entityManager.find(Stock.class, stockId).getCurrentPrice())
                .isEqualTo(11_000);
    }

    @Test
    @DisplayName("거래량 0이면 종가는 기준가이고 다음 기준가도 같다")
    void noVolumeKeepsBase() {
        long stockId = openedStock();

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getClosePrice()).isEqualTo(10_000);
        assertThat(day(stockId, 2).getBasePrice()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("거래일 전환 시 확정한 종목별 종가를 돌려주며, 거래량 0인 종목은 기준가다")
    void changeTradingDayReturnsCloses() {
        long traded = openedStock(1, 10L, "가나다");
        long untraded = openedStock(1, 11L, "라마바");
        executionService.applyExecution(LEAGUE_ID, traded, 1, 12_300, 2);

        Map<Long, Long> closes = service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(closes).containsExactlyInAnyOrderEntriesOf(Map.of(
                traded, 12_300L,
                untraded, 10_000L));
    }

    @Test
    @DisplayName("새 거래일 거래량은 0부터 시작한다")
    void resetsVolume() {
        long stockId = openedStock();
        executionService.applyExecution(LEAGUE_ID, stockId, 1, 10_500, 7);

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 1).getVolume()).isEqualTo(7);
        assertThat(day(stockId, 2).getVolume()).isZero();
    }

    @Test
    @DisplayName("종가가 100원 단위로 절사되는 기준가에서 상·하한가를 계산한다")
    void limitBoundaryRounding() {
        long stockId = openedStock();
        executionService.applyExecution(LEAGUE_ID, stockId, 1, 12_300, 1);

        service.changeTradingDay(LEAGUE_ID, 1);

        assertThat(day(stockId, 2).getLowerLimitPrice()).isEqualTo(8_700);
        assertThat(day(stockId, 2).getUpperLimitPrice()).isEqualTo(15_900);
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
    @DisplayName("리그 종료 시 7일차 종가는 마지막 체결가로 확정되고 다음 거래일 시세는 만들지 않는다")
    void closeLastTradingDay() {
        long stockId = openedStock(7);
        executionService.applyExecution(LEAGUE_ID, stockId, 7, 11_000, 3);

        service.closeLastTradingDay(LEAGUE_ID, 7);

        assertThat(day(stockId, 7).getClosePrice()).isEqualTo(11_000);
        assertThat(rowCount(stockId)).isEqualTo(1);
    }

    @Test
    @DisplayName("7일차 거래량이 0이면 종가는 기준가다")
    void closeLastTradingDayNoVolume() {
        long stockId = openedStock(7);
        // 현재가가 기준가와 달라도 거래량이 0이면 기준가로 확정된다
        entityManager.find(Stock.class, stockId).applyTrade(12_000);
        entityManager.flush();

        service.closeLastTradingDay(LEAGUE_ID, 7);

        assertThat(day(stockId, 7).getClosePrice()).isEqualTo(10_000);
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
