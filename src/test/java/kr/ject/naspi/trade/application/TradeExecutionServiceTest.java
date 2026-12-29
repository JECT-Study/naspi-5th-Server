package kr.ject.naspi.trade.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.ject.naspi.asset.application.AssetTradeService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.market.application.StockExecutionService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeOrder;
import kr.ject.naspi.trade.domain.TradeSide;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 현재가 즉시 체결(ORD-02, ORD-03, ORD-06)과 체결 내역 조회(ORD-13)를 실제 DB로 검증한다. 동시 주문이 각자
 * 트랜잭션을 커밋해야 하므로 테스트 트랜잭션을 쓰지 않는다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({TradeExecutionService.class, TradeHistoryService.class, AssetTradeService.class,
        LeagueTradingService.class, LeagueQueryService.class, StockQueryService.class,
        StockExecutionService.class, LocalStockSnapshotCache.class,
        TradeExecutionServiceTest.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TradeExecutionServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 10, 0);
    private static final long PRICE = 112_000;
    private static final long CASH = 1_120_000;
    private static final long QUANTITY = 10;

    @TestConfiguration
    static class Config {

        @Bean
        SettableClock clock() {
            return new SettableClock();
        }
    }

    /** 테스트가 현재 시각을 옮길 수 있는 시계. */
    static class SettableClock extends Clock {

        private volatile LocalDateTime now = NOW;

        @Override
        public ZoneId getZone() {
            return ClockConfig.KST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.atZone(ClockConfig.KST).toInstant();
        }
    }

    @MockitoBean
    private MemberService memberService;

    @Autowired
    private TradeExecutionService service;

    @Autowired
    private TradeHistoryService historyService;

    @Autowired
    private LeagueTradingService leagueTradingService;

    @Autowired
    private SettableClock clock;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private long leagueId;
    private long playerId;
    private long otherPlayerId;
    private long stockId;
    private long otherStockId;

    @BeforeEach
    void setUp() {
        clock.now = NOW;
        tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            League league = League.create(LeagueName.of("리그"), InviteCode.of("TRADEAA"),
                    NOW.minusDays(1));
            entityManager.persist(league);
            entityManager.flush();
            leagueId = league.getId();
            List<Player> players = new ArrayList<>();
            for (long memberId = 1; memberId <= 3; memberId++) {
                Player player = Player.enter(leagueId, memberId, NOW.minusDays(1));
                player.completeListing(NOW.minusDays(1));
                entityManager.persist(player);
                players.add(player);
            }
            league.start(players, NOW);
            TradingDay.of(leagueId, league.tradingSchedule()).forEach(entityManager::persist);
            entityManager.flush();
            playerId = players.get(0).getId();
            otherPlayerId = players.get(1).getId();
            stockId = stock(playerId, 1);
            otherStockId = stock(otherPlayerId, 2);
            for (long id : new long[] {playerId, otherPlayerId}) {
                entityManager.persist(Account.open(leagueId, id, CASH));
                entityManager.persist(Holding.allocate(leagueId, id, stockId, QUANTITY));
                entityManager.persist(Holding.allocate(leagueId, id, otherStockId, QUANTITY));
            }
        });
    }

    private long stock(long listerId, int color) {
        Stock stock = Stock.list(leagueId, listerId, StockName.of("종목" + color),
                StockDescription.of("소개"), color);
        stock.open();
        stock.changePrice(PRICE);
        entityManager.persist(stock);
        entityManager.flush();
        entityManager.persist(StockDailyPrice.open(leagueId, stock.getId(), 1,
                Stock.OPENING_PRICE));
        return stock.getId();
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> List.of("Trade", "Holding", "Account",
                "StockDailyPrice", "Stock", "TradingDay", "Player", "League").forEach(entity ->
                entityManager.createQuery("delete from " + entity).executeUpdate()));
    }

    @Test
    @DisplayName("매수는 상대 주문 없이 현재가로 전량 즉시 체결되고, 보유 현금을 모두 쓸 수 있다")
    void buy() {
        TradeResult result = service.execute(order(TradeSide.BUY, 10, "r1"));

        assertThat(result.price()).isEqualTo(PRICE);
        assertThat(result.quantity()).isEqualTo(10);
        assertThat(result.amount()).isEqualTo(CASH);
        assertThat(result.executedAt()).isEqualTo(NOW);
        assertThat(deposit()).isZero();
        assertThat(quantity()).isEqualTo(20);
        assertThat(volume()).isEqualTo(10);
        assertThat(trades()).singleElement().satisfies(trade -> {
            assertThat(trade.getPlayerId()).isEqualTo(playerId);
            assertThat(trade.getSide()).isEqualTo(TradeSide.BUY);
            assertThat(trade.getTradingDay()).isEqualTo(1);
        });
        // 매매는 현재가를 바꾸지 않는다
        assertThat(tx.<Long>execute(s -> entityManager.find(Stock.class, stockId)
                .getCurrentPrice())).isEqualTo(PRICE);
    }

    @Test
    @DisplayName("매도는 현재가로 전량 즉시 체결되고, 자사주도 최소 유지분 없이 전량 매도할 수 있다")
    void sellAllOwnStock() {
        TradeResult result = service.execute(order(TradeSide.SELL, QUANTITY, "r1"));

        assertThat(result.amount()).isEqualTo(PRICE * QUANTITY);
        assertThat(deposit()).isEqualTo(CASH + PRICE * QUANTITY);
        assertThat(quantity()).isZero();
    }

    @Test
    @DisplayName("현금이나 보유 수량이 부족하면 거절하고 아무것도 바꾸지 않는다")
    void rejectInsufficientAssets() {
        assertRejected(order(TradeSide.BUY, 11, "r1"), ErrorCode.INSUFFICIENT_DEPOSIT);
        assertRejected(order(TradeSide.SELL, 11, "r2"), ErrorCode.INSUFFICIENT_QUANTITY);

        assertUnchanged();
    }

    @Test
    @DisplayName("주문 수량은 1주 단위의 양의 정수여야 하고, 리그에 없는 종목은 주문할 수 없다")
    void rejectInvalidOrder() {
        assertRejected(order(TradeSide.BUY, 0, "r1"), ErrorCode.INVALID_ORDER_QUANTITY);
        assertRejected(new TradeOrder(leagueId, playerId, 999_999L, TradeSide.BUY, 1, "r2"),
                ErrorCode.STOCK_NOT_FOUND);

        assertUnchanged();
    }

    @Test
    @DisplayName("탈퇴한 참여자는 매수도 매도도 할 수 없다")
    void rejectWithdrawn() {
        tx.executeWithoutResult(s -> account().closeForWithdrawal());

        assertRejected(order(TradeSide.BUY, 1, "r1"), ErrorCode.WITHDRAWN_PLAYER);
        assertRejected(order(TradeSide.SELL, 1, "r2"), ErrorCode.WITHDRAWN_PLAYER);
    }

    @Test
    @DisplayName("거래일 전환이 처리되기 전이면 체결하지 않고 전환 대기로 알린다")
    void pendingTradingDay() {
        clock.now = LocalDateTime.of(2026, 11, 18, 9, 0);

        assertRejected(order(TradeSide.BUY, 1, "r1"), ErrorCode.TRADING_DAY_CHANGE_PENDING);

        assertUnchanged();
    }

    @Test
    @DisplayName("같은 요청 ID가 다시 오면 가격이 바뀌었거나 리그가 종료됐어도 새로 체결하지 않고 처음 체결 결과를 응답한다")
    void sameRequestReturnsFirstResult() {
        final TradeResult first = service.execute(order(TradeSide.BUY, 1, "r1"));
        changePrice(200_000);
        assertThat(service.execute(order(TradeSide.BUY, 1, "r1"))).isEqualTo(first);
        endLeague();
        assertThat(service.execute(order(TradeSide.BUY, 1, "r1"))).isEqualTo(first);

        assertThat(trades()).hasSize(1);
        assertThat(deposit()).isEqualTo(CASH - PRICE);
        assertRejected(order(TradeSide.BUY, 1, "r2"), ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    @Test
    @DisplayName("요청 ID는 플레이어마다 따로 확인하므로 다른 참여자의 같은 요청 ID는 새로 체결한다")
    void requestIdIsPerPlayer() {
        service.execute(order(TradeSide.BUY, 1, "r1"));
        service.execute(new TradeOrder(leagueId, otherPlayerId, stockId, TradeSide.BUY, 1, "r1"));

        assertThat(trades()).hasSize(2);
    }

    @Test
    @DisplayName("같은 요청 ID가 동시에 여러 번 와도 한 번만 체결되고 모두 같은 결과를 받는다")
    void concurrentSameRequest() throws Exception {
        List<TradeResult> results = runTogether(
                Collections.nCopies(8, order(TradeSide.BUY, 1, "same")));

        assertThat(results).hasSize(8).doesNotContainNull();
        assertThat(results.stream().distinct()).hasSize(1);
        assertThat(trades()).hasSize(1);
        assertThat(deposit()).isEqualTo(CASH - PRICE);
        assertThat(volume()).isEqualTo(1);
    }

    @Test
    @DisplayName("동시에 매수해도 보유 현금을 초과해 체결되지 않는다")
    void concurrentBuysWithinCash() throws Exception {
        List<TradeOrder> orders = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            orders.add(order(TradeSide.BUY, 3, "b" + i));
        }

        List<TradeResult> results = runTogether(orders);

        assertThat(results.stream().filter(Objects::nonNull)).hasSize(3);
        assertThat(deposit()).isEqualTo(CASH - PRICE * 9);
        assertThat(quantity()).isEqualTo(QUANTITY + 9);
        assertThat(volume()).isEqualTo(9);
    }

    @Test
    @DisplayName("동시에 매도해도 보유 수량을 초과해 체결되지 않는다")
    void concurrentSellsWithinHolding() throws Exception {
        List<TradeOrder> orders = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            orders.add(order(TradeSide.SELL, 3, "s" + i));
        }

        List<TradeResult> results = runTogether(orders);

        assertThat(results.stream().filter(Objects::nonNull)).hasSize(3);
        assertThat(deposit()).isEqualTo(CASH + PRICE * 9);
        assertThat(quantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("주가가 바뀌는 중에 들어온 주문은 변경 전 또는 변경 후 가격 하나로 체결되고 정산 금액도 그 가격과 같다")
    void concurrentPriceChange() throws Exception {
        List<Callable<TradeResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TradeOrder order = order(TradeSide.SELL, 1, "p" + i);
            tasks.add(() -> service.execute(order));
        }
        tasks.add(2, () -> {
            changePrice(PRICE + 1_000);
            return null;
        });

        long expected = CASH;
        for (TradeResult result : callTogether(tasks)) {
            if (result != null) {
                assertThat(result.price()).isIn(PRICE, PRICE + 1_000);
                assertThat(result.amount()).isEqualTo(result.price());
                expected += result.price();
            }
        }
        assertThat(trades()).hasSize(5);
        assertThat(deposit()).isEqualTo(expected);
    }

    @Test
    @DisplayName("진행 중인 리그에서 본인의 체결만 최신순으로, 전체 종목 또는 특정 종목 기준으로 조회한다")
    void findMine() {
        final long first = service.execute(order(TradeSide.BUY, 1, "r1")).tradeId();
        service.execute(new TradeOrder(leagueId, otherPlayerId, stockId, TradeSide.BUY, 1, "x"));
        clock.now = NOW.plusMinutes(1);
        final long second = service.execute(new TradeOrder(
                leagueId, playerId, otherStockId, TradeSide.SELL, 2, "r2")).tradeId();

        assertThat(historyService.findMine(1L, leagueId, null))
                .extracting(TradeHistory::tradeId).containsExactly(second, first);
        assertThat(historyService.findMine(1L, leagueId, otherStockId)).containsExactly(
                new TradeHistory(second, otherStockId, "종목2", 2, TradeSide.SELL, PRICE, 2,
                        NOW.plusMinutes(1)));
        assertThat(historyService.findMine(3L, leagueId, null)).isEmpty();
    }

    @Test
    @DisplayName("입장하지 않은 회원, 리그에 없는 종목, 종료된 리그의 체결 내역 조회는 거절한다")
    void rejectHistory() {
        assertHistoryRejected(99L, null, ErrorCode.FORBIDDEN);
        assertHistoryRejected(1L, 999_999L, ErrorCode.STOCK_NOT_FOUND);
        endLeague();
        assertHistoryRejected(1L, null, ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    private void assertHistoryRejected(long memberId, Long stock, ErrorCode code) {
        assertThatThrownBy(() -> historyService.findMine(memberId, leagueId, stock))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(code);
    }

    private TradeOrder order(TradeSide side, long quantity, String requestId) {
        return new TradeOrder(leagueId, playerId, stockId, side, quantity, requestId);
    }

    private void assertRejected(TradeOrder order, ErrorCode code) {
        assertThatThrownBy(() -> service.execute(order)).isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(code);
    }

    private void assertUnchanged() {
        assertThat(trades()).isEmpty();
        assertThat(deposit()).isEqualTo(CASH);
        assertThat(quantity()).isEqualTo(QUANTITY);
        assertThat(volume()).isZero();
    }

    /** 뉴스 발행과 같이 리그 락을 잡고 현재가를 바꾼다. */
    private void changePrice(long price) {
        tx.executeWithoutResult(s -> {
            leagueTradingService.lockIfStarted(leagueId);
            entityManager.find(Stock.class, stockId).changePrice(price);
        });
    }

    private void endLeague() {
        tx.executeWithoutResult(s -> {
            League league = entityManager.find(League.class, leagueId);
            league.end(league.getEndsAt());
        });
    }

    /** 모두 준비된 뒤 한꺼번에 주문한다. 자산 부족으로 거절된 주문의 결과는 {@code null}이다. */
    private List<TradeResult> runTogether(List<TradeOrder> orders) throws Exception {
        List<Callable<TradeResult>> tasks = new ArrayList<>();
        for (TradeOrder order : orders) {
            tasks.add(() -> {
                try {
                    return service.execute(order);
                } catch (NaspiBizException e) {
                    assertThat(e.getErrorCode()).isIn(ErrorCode.INSUFFICIENT_DEPOSIT,
                            ErrorCode.INSUFFICIENT_QUANTITY);
                    return null;
                }
            });
        }
        return callTogether(tasks);
    }

    private static List<TradeResult> callTogether(List<Callable<TradeResult>> tasks)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<TradeResult>> futures = new ArrayList<>();
            for (Callable<TradeResult> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<TradeResult> results = new ArrayList<>();
            for (Future<TradeResult> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private Account account() {
        return entityManager.createQuery(
                        "select a from Account a where a.playerId = :p", Account.class)
                .setParameter("p", playerId).getSingleResult();
    }

    private long deposit() {
        return tx.execute(s -> account().getDeposit());
    }

    private long quantity() {
        return tx.execute(s -> entityManager.createQuery("select h.quantity from Holding h "
                        + "where h.playerId = :p and h.stockId = :s", Long.class)
                .setParameter("p", playerId).setParameter("s", stockId).getSingleResult());
    }

    private long volume() {
        return tx.execute(s -> entityManager.createQuery(
                        "select p from StockDailyPrice p where p.stockId = :s",
                        StockDailyPrice.class)
                .setParameter("s", stockId).getSingleResult().getVolume());
    }

    private List<Trade> trades() {
        return tx.execute(s -> entityManager.createQuery(
                "select t from Trade t order by t.id", Trade.class).getResultList());
    }
}
