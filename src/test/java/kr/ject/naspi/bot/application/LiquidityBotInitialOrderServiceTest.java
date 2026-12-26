package kr.ject.naspi.bot.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.order.application.LimitOrderService;
import kr.ject.naspi.order.application.LimitOrderTestConfig;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.OrderQueryService;
import kr.ject.naspi.order.application.PlaceLimitOrder;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@DataJpaTest
@Import({LiquidityBotInitialOrderService.class, LiquidityBotOrderService.class,
        AssetQueryService.class, LimitOrderTestConfig.class,
        StockTradingDayService.class, LiquidityBotInitialOrderServiceTest.FixedClockConfig.class})
class LiquidityBotInitialOrderServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final long BOT = 99L;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST);
        }
    }

    @MockitoBean
    private MemberService memberService;

    @Autowired
    private LiquidityBotInitialOrderService service;

    @Autowired
    private LimitOrderService limitOrderService;

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("봇 명의로 모든 상장 종목에 매수 지정가 50주(9,900원)와 매도 지정가 50주(10,100원)를 접수한다")
    void placesBuyAndSellForEveryStock() {
        for (int stockCount : new int[] {3, 10}) {
            long bot = BOT + stockCount;
            long leagueId = league(stockCount, stockCount == 3 ? "GGGGGGG" : "HHHHHHH", bot);

            service.placeInitialOrders(leagueId, bot);

            List<OpenLimitOrder> open = orderQueryService.findOpenLimitOrders(leagueId, bot);
            assertThat(open).hasSize(stockCount * 2);
            assertThat(open).filteredOn(order -> order.side() == OrderSide.BUY)
                    .hasSize(stockCount)
                    .allMatch(order -> order.price() == 9_900 && order.remainingQuantity() == 50);
            assertThat(open).filteredOn(order -> order.side() == OrderSide.SELL)
                    .hasSize(stockCount)
                    .allMatch(order -> order.price() == 10_100 && order.remainingQuantity() == 50);
            assertThat(open).extracting(OpenLimitOrder::stockId).doesNotContainNull()
                    .hasSize(stockCount * 2);
        }
    }

    @Test
    @DisplayName("초기 주문은 상장 순으로 종목마다 매수 다음 매도 순서로 접수한다")
    void ordersInListingSequence() {
        long leagueId = league(3, "BBBBBBB");

        service.placeInitialOrders(leagueId, BOT);

        List<OpenLimitOrder> open = orderQueryService.findOpenLimitOrders(leagueId, BOT);
        assertThat(open).extracting(OpenLimitOrder::side).containsExactly(
                OrderSide.BUY, OrderSide.SELL, OrderSide.BUY, OrderSide.SELL, OrderSide.BUY,
                OrderSide.SELL);
        assertThat(open).extracting(OpenLimitOrder::stockId).isSorted();
    }

    @Test
    @DisplayName("초기 주문 접수 시 매수는 지정 가격 × 수량만큼 현금을, 매도는 수량만큼 주식을 예약한다")
    void reservesCashAndStock() {
        long leagueId = league(3, "CCCCCCC");

        service.placeInitialOrders(leagueId, BOT);

        Account account = entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult();
        assertThat(account.getReservedDeposit()).isEqualTo(9_900L * 50 * 3);
        List<Holding> holdings = entityManager.getEntityManager().createQuery(
                        "select h from Holding h where h.leagueId = :l and h.playerId = :p",
                        Holding.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getResultList();
        assertThat(holdings).hasSize(3)
                .allMatch(holding -> holding.getReservedQuantity() == 50);
    }

    @Test
    @DisplayName("초기 주문은 중복 수행하지 않고 주문 이력에 없는 주문만 접수한다")
    void skipsAlreadyPlacedOrders() {
        long leagueId = league(3, "DDDDDDD");
        long firstStock = stockIds(leagueId).getFirst();
        long placedId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                firstStock, OrderSide.BUY, 9_900, 50)).orderId();

        service.placeInitialOrders(leagueId, BOT);

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).hasSize(6)
                .extracting(OpenLimitOrder::orderId).contains(placedId);
        service.placeInitialOrders(leagueId, BOT);
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).hasSize(6);
        assertThat(quotesOf(leagueId)).hasSize(3);
    }

    @Test
    @DisplayName("봇 주문끼리는 체결하지 않는다")
    void botOrdersDoNotMatchEachOther() {
        long leagueId = league(3, "EEEEEEE");

        service.placeInitialOrders(leagueId, BOT);

        Long trades = entityManager.getEntityManager()
                .createQuery("select count(t) from Trade t where t.leagueId = :l", Long.class)
                .setParameter("l", leagueId).getSingleResult();
        assertThat(trades).isZero();
        Long pending = entityManager.getEntityManager()
                .createQuery("select count(o) from Order o where o.leagueId = :l"
                        + " and o.status = :s", Long.class)
                .setParameter("l", leagueId).setParameter("s", OrderStatus.PENDING)
                .getSingleResult();
        assertThat(pending).isEqualTo(6);
    }

    @Test
    @DisplayName("초기 주문의 호가 산정 기준 가격 10,000원을 종목별로 저장한다")
    void savesOpeningBotQuote() {
        long leagueId = league(3, "FFFFFFF");

        service.placeInitialOrders(leagueId, BOT);

        assertThat(quotesOf(leagueId)).hasSize(3)
                .allMatch(quote -> quote.getReferencePrice() == 10_000
                        && quote.getBotPlayerId() == BOT
                        && quote.getUpdatedAt().equals(NOW));
        assertThat(quotesOf(leagueId)).extracting(BotQuote::getStockId)
                .containsExactlyInAnyOrderElementsOf(stockIds(leagueId));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("봇 초기 주문은 리그 시작 트랜잭션 밖에서 호출할 수 없다")
    void requiresTransaction() {
        assertThatThrownBy(() -> service.placeInitialOrders(1L, BOT))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private List<BotQuote> quotesOf(long leagueId) {
        return entityManager.getEntityManager()
                .createQuery("select q from BotQuote q where q.leagueId = :l", BotQuote.class)
                .setParameter("l", leagueId).getResultList();
    }

    private List<Long> stockIds(long leagueId) {
        return entityManager.getEntityManager()
                .createQuery("select s.id from Stock s where s.leagueId = :l order by s.id",
                        Long.class)
                .setParameter("l", leagueId).getResultList();
    }

    /** 시작된 리그에 종목 stockCount개를 상장·개시하고, 봇에게 초기 배분 수준의 자산을 준다. */
    private long league(int stockCount, String inviteCode) {
        return league(stockCount, inviteCode, BOT);
    }

    private long league(int stockCount, String inviteCode, long bot) {
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of(inviteCode), NOW.minusDays(1)));
        List<Player> players = LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                .mapToObj(memberId -> {
                    Player player = Player.enter(league.getId(), memberId, NOW.minusDays(1));
                    player.completeListing(NOW.minusDays(1));
                    return player;
                })
                .toList();
        league.start(players, NOW);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
        entityManager.persistAndFlush(league);

        long leagueId = league.getId();
        entityManager.persist(Account.open(leagueId, bot, 75_000_000));
        for (int i = 1; i <= stockCount; i++) {
            Stock stock = Stock.list(leagueId, bot * 100 + i, StockName.of("종목" + i),
                    StockDescription.of("소개"), i);
            stock.open();
            long stockId = entityManager.persistAndGetId(stock, Long.class);
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
            entityManager.persist(Holding.allocate(leagueId, bot, stockId, 250));
        }
        entityManager.flush();
        return leagueId;
    }
}
