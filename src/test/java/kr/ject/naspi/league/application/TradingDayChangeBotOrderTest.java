package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.bot.application.LiquidityBotOrderService;
import kr.ject.naspi.bot.application.LiquidityBotRunService;
import kr.ject.naspi.bot.application.LiquidityBotTradingDayOrderService;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.market.application.FinalEvaluationPriceUseCase;
import kr.ject.naspi.market.application.StockExecutionService;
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
import kr.ject.naspi.order.application.TradeQueryService;
import kr.ject.naspi.order.domain.CancelReason;
import kr.ject.naspi.order.domain.Order;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 거래일 전환 시 봇 주문 접수(BOT-05)와 리그 종료 시 봇 주문 취소를 실제 빈으로 검증한다. */
@ActiveProfiles("test")
@DataJpaTest
@Import({TradingDayChangeUseCase.class, LeagueEndUseCase.class,
        LeagueEndAggregationUseCase.class, StockTradingDayService.class,
        DailyAssetSnapshotUseCase.class, AssetQueryService.class, LimitOrderTestConfig.class,
        LiquidityBotTradingDayOrderService.class, LiquidityBotOrderService.class,
        LiquidityBotRunService.class, TradeQueryService.class, LeagueResultUseCase.class,
        FinalEvaluationPriceUseCase.class, LeagueJoinLimit.class, MutableClock.Config.class})
class TradingDayChangeBotOrderTest {

    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final LocalDateTime DAY2 = LocalDateTime.of(2026, 11, 16, 9, 0);
    private static final long BOT = 99_000L;
    private static final long USER = 5_000L;

    @MockitoBean
    private MemberService memberService;

    @Autowired
    private TradingDayChangeUseCase changeUseCase;

    @Autowired
    private LeagueEndUseCase endUseCase;

    @Autowired
    private LeagueEndAggregationUseCase aggregationUseCase;

    @Autowired
    private LiquidityBotRunService runService;

    @Autowired
    private LimitOrderService limitOrderService;

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private StockExecutionService executionService;

    @Autowired
    private MutableClock clock;

    @Autowired
    private TestEntityManager entityManager;

    @BeforeEach
    void stubNames() {
        given(memberService.getNames(any())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(), id -> "회원" + id));
        });
    }

    @Test
    @DisplayName("거래일 전환 처리에서 이전 거래일 주문 만료와 새 기준가 적용 후 봇이 모든 종목에 해당 거래일 기준가로 매수·매도 주문을 접수한다")
    void placesBotOrdersAtBasePrice() {
        long leagueId = league(2, "AAAAAAA");
        List<Long> stocks = stockIds(leagueId);
        stocks.forEach(stockId -> executionService.applyExecution(leagueId, stockId, 1, 12_000,
                3));
        clock.setTo(DAY2);

        changeUseCase.change(leagueId, DAY2);

        List<OpenLimitOrder> open = orderQueryService.findOpenLimitOrders(leagueId, BOT);
        assertThat(open).extracting(OpenLimitOrder::stockId, OpenLimitOrder::side,
                        OpenLimitOrder::price)
                .containsExactlyInAnyOrder(
                        tuple(stocks.get(0), OrderSide.BUY, 11_900L),
                        tuple(stocks.get(0), OrderSide.SELL, 12_100L),
                        tuple(stocks.get(1), OrderSide.BUY, 11_900L),
                        tuple(stocks.get(1), OrderSide.SELL, 12_100L));
        assertThat(open).allMatch(order -> order.remainingQuantity() > 0);
        assertThat(ordersOf(leagueId, BOT)).allMatch(order -> order.getTradingDay() == 2);
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getReferencePrice() == 12_000
                && quote.getUpdatedAt().equals(DAY2));
    }

    @Test
    @DisplayName("거래일 기준가 25,000원이면 가격 차 250원의 100원 미만 절사값 200원으로 매수 24,800원·매도 25,200원을 접수한다")
    void basePriceGapAboveTick() {
        long leagueId = league(1, "BBBBBBB");
        long stockId = stockIds(leagueId).getFirst();
        executionService.applyExecution(leagueId, stockId, 1, 25_000, 3);
        clock.setTo(DAY2);

        changeUseCase.change(leagueId, DAY2);

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .extracting(OpenLimitOrder::side, OpenLimitOrder::price)
                .containsExactlyInAnyOrder(tuple(OrderSide.BUY, 24_800L),
                        tuple(OrderSide.SELL, 25_200L));
    }

    @Test
    @DisplayName("거래일 전환 주문 가격이 당일 상·하한가를 벗어나면 상·하한가를 적용한다")
    void clampsToDailyLimit() {
        long leagueId = league(1, "CCCCCCC");
        long stockId = stockIds(leagueId).getFirst();
        executionService.applyExecution(leagueId, stockId, 1, 200, 3);
        clock.setTo(DAY2);

        changeUseCase.change(leagueId, DAY2);

        // 기준가 200원이면 상·하한가가 200원이고 가격 차 100원의 매수 100원·매도 300원이 모두 보정된다
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .extracting(OpenLimitOrder::side, OpenLimitOrder::price)
                .containsExactlyInAnyOrder(tuple(OrderSide.BUY, 200L),
                        tuple(OrderSide.SELL, 200L));
    }

    @Test
    @DisplayName("거래일 전환 시 봇의 이전 거래일 미체결 주문은 만료되어 예약이 해제되고 새 거래일 주문으로 다시 접수된다")
    void expiresBotOrdersBeforeNewOrders() {
        long leagueId = league(1, "DDDDDDD");
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = placeBot(leagueId, stockId, OrderSide.BUY, 9_900, 50);
        final long sellId = placeBot(leagueId, stockId, OrderSide.SELL, 10_100, 50);
        clock.setTo(DAY2);

        changeUseCase.change(leagueId, DAY2);
        entityManager.flush();
        entityManager.clear();

        for (long id : List.of(buyId, sellId)) {
            Order expired = entityManager.find(Order.class, id);
            assertThat(expired.getStatus()).isEqualTo(OrderStatus.EXPIRED);
            assertThat(expired.getCancelReason()).isEqualTo(CancelReason.TRADING_DAY_EXPIRED);
            assertThat(expired.getCanceledAt()).isEqualTo(DAY2);
        }
        List<OpenLimitOrder> open = orderQueryService.findOpenLimitOrders(leagueId, BOT);
        assertThat(open).hasSize(2).extracting(OpenLimitOrder::orderId)
                .doesNotContain(buyId, sellId);
        long reservedCash = open.stream().filter(o -> o.side() == OrderSide.BUY)
                .mapToLong(o -> o.price() * o.remainingQuantity()).sum();
        long reservedQuantity = open.stream().filter(o -> o.side() == OrderSide.SELL)
                .mapToLong(OpenLimitOrder::remainingQuantity).sum();
        Account account = entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult();
        Holding holding = entityManager.getEntityManager().createQuery(
                        "select h from Holding h where h.leagueId = :l and h.playerId = :p",
                        Holding.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult();
        assertThat(account.getReservedDeposit()).isEqualTo(reservedCash);
        assertThat(holding.getReservedQuantity()).isEqualTo(reservedQuantity);
    }

    @Test
    @DisplayName("거래일 전환 시 봇 주문끼리는 체결되지 않고 체결 기록이 생기지 않는다")
    void noTradeAtChange() {
        long leagueId = league(2, "EEEEEEE");
        clock.setTo(DAY2);

        changeUseCase.change(leagueId, DAY2);

        assertThat(tradeCount(leagueId)).isZero();
    }

    @Test
    @DisplayName("거래일 전환이 커밋된 뒤 사용자 주문은 봇 주문이 접수된 시장에서 체결된다")
    void userOrderSeesBotOrdersAfterChange() {
        long leagueId = league(1, "FFFFFFF");
        long stockId = stockIds(leagueId).getFirst();
        executionService.applyExecution(leagueId, stockId, 1, 12_000, 3);
        clock.setTo(DAY2);
        changeUseCase.change(leagueId, DAY2);

        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, USER, stockId,
                OrderSide.BUY, 12_100, 5));

        assertThat(tradeCount(leagueId)).isEqualTo(1);
    }

    @Test
    @DisplayName("놓친 거래일 전환을 여러 일차 보정해도 봇 주문은 마지막 거래일 기준가로 한 번만 접수한다")
    void catchUpPlacesOnce() {
        long leagueId = league(2, "GGGGGGG");
        LocalDateTime at = DAY2.plusDays(2);
        clock.setTo(at);

        changeUseCase.change(leagueId, at);

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).hasSize(4);
        assertThat(ordersOf(leagueId, BOT)).filteredOn(order -> order.getTradingDay() == 4)
                .hasSize(4);
        assertThat(ordersOf(leagueId, BOT)).filteredOn(order -> order.getTradingDay() != 4)
                .allMatch(order -> !order.getStatus().isOpen());
    }

    @Test
    @DisplayName("리그 종료 시각이 지나 밀린 전환을 보정할 때는 봇 주문을 접수하지 않는다")
    void noBotOrdersAfterEndDue() {
        long leagueId = league(1, "HHHHHHH");
        LocalDateTime after = endsAt(leagueId).plusDays(1);
        clock.setTo(after);

        changeUseCase.change(leagueId, after);

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).isEmpty();
    }

    @Test
    @DisplayName("리그가 종료되면 봇의 미체결 주문이 리그 종료 사유로 취소되고 예약 자산이 해제된다")
    void leagueEndCancelsBotOrders() {
        long leagueId = league(1, "IIIIIII");
        final long stockId = stockIds(leagueId).getFirst();
        LocalDateTime sixth = STARTED_AT.toLocalDate().plusDays(6).atTime(9, 0);
        clock.setTo(sixth);
        changeUseCase.change(leagueId, sixth);
        final long botOrderId = orderQueryService.findOpenLimitOrders(leagueId, BOT).getFirst()
                .orderId();
        LocalDateTime endsAt = endsAt(leagueId);
        clock.setTo(endsAt);

        assertThat(endUseCase.end(leagueId, endsAt)).isTrue();
        assertThat(aggregationUseCase.aggregate(leagueId, endsAt)).isTrue();
        entityManager.flush();
        entityManager.clear();

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).isEmpty();
        Order canceled = entityManager.find(Order.class, botOrderId);
        assertThat(canceled.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(canceled.getCancelReason()).isEqualTo(CancelReason.LEAGUE_ENDED);
        assertThat(entityManager.getEntityManager().createQuery(
                        "select a.reservedDeposit from Account a where a.leagueId = :l"
                                + " and a.playerId = :p", Long.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult())
                .isZero();
        assertThat(entityManager.getEntityManager().createQuery(
                        "select h.reservedQuantity from Holding h where h.leagueId = :l"
                                + " and h.playerId = :p and h.stockId = :s", Long.class)
                .setParameter("l", leagueId).setParameter("p", BOT).setParameter("s", stockId)
                .getSingleResult()).isZero();
    }

    @Test
    @DisplayName("리그 종료 처리 중 밀린 거래일 전환을 보정해도 봇 주문 없이 종료된다")
    void leagueEndCatchUpWithoutBotOrders() {
        long leagueId = league(1, "JJJJJJJ");
        LocalDateTime endsAt = endsAt(leagueId);
        clock.setTo(endsAt);

        assertThat(endUseCase.end(leagueId, endsAt)).isTrue();
        assertThat(aggregationUseCase.aggregate(leagueId, endsAt)).isTrue();

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).isEmpty();
    }

    @Test
    @DisplayName("거래일 전환 주문 후 정기 실행은 09:00 정각이 아니라 09:30부터 해당 거래일 기준가를 직전 기준 가격으로 실행한다")
    void firstRunAfterChangeAt0930() {
        long leagueId = league(1, "KKKKKKK");
        long stockId = stockIds(leagueId).getFirst();
        executionService.applyExecution(leagueId, stockId, 1, 12_000, 3);
        clock.setTo(DAY2);
        changeUseCase.change(leagueId, DAY2);

        clock.setTo(DAY2.plusSeconds(5));
        assertThat(runService.runIfDue(leagueId)).isFalse();
        clock.setTo(DAY2.plusMinutes(29).plusSeconds(59));
        assertThat(runService.runIfDue(leagueId)).isFalse();

        LocalDateTime at = DAY2.plusMinutes(30);
        clock.setTo(at);
        assertThat(runService.runIfDue(leagueId)).isTrue();
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getReferencePrice() == 12_000
                && quote.getUpdatedAt().equals(at));
    }

    @Test
    @DisplayName("기동 직후 늦게 처리된 거래일 전환 주문은 이미 지난 회차로 다시 실행되지 않는다")
    void lateChangeDoesNotRunImmediately() {
        long leagueId = league(1, "LLLLLLL");
        LocalDateTime late = DAY2.plusMinutes(75);
        clock.setTo(late);
        changeUseCase.change(leagueId, late);

        clock.setTo(late.plusSeconds(10));
        assertThat(runService.runIfDue(leagueId)).isFalse();
        clock.setTo(DAY2.plusMinutes(90));
        assertThat(runService.runIfDue(leagueId)).isTrue();
    }

    @Test
    @DisplayName("리그가 종료 상태로 바뀐 뒤에는 봇 정기 실행이 주문을 내지 않고 종료가 우선한다")
    void endWinsOverBotRun() {
        long leagueId = league(1, "MMMMMMM");
        LocalDateTime sixth = STARTED_AT.toLocalDate().plusDays(6).atTime(9, 0);
        clock.setTo(sixth);
        changeUseCase.change(leagueId, sixth);
        final List<Long> before = orderQueryService.findOpenLimitOrders(leagueId, BOT).stream()
                .map(OpenLimitOrder::orderId).toList();
        LocalDateTime endsAt = endsAt(leagueId);
        clock.setTo(endsAt);
        assertThat(endUseCase.end(leagueId, endsAt)).isTrue();
        clock.setTo(endsAt.plusMinutes(30));

        try {
            assertThat(runService.runIfDue(leagueId)).isFalse();
        } catch (kr.ject.naspi.global.exception.NaspiBizException expected) {
            assertThat(expected.getErrorCode())
                    .isEqualTo(kr.ject.naspi.global.exception.ErrorCode.LEAGUE_ALREADY_ENDED);
        }

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT).stream()
                .map(OpenLimitOrder::orderId).toList()).isEqualTo(before);
    }

    @Test
    @DisplayName("봇이 없는 진행 중 리그는 거래일 전환 시 봇 주문을 건너뛰고 전환은 정상 진행한다")
    void skipsBotOrdersWithoutBot() {
        long leagueId = league(1, "NNNNNNN");
        entityManager.flush();
        entityManager.getEntityManager().createQuery(
                "delete from BotQuote q where q.leagueId = :l")
                .setParameter("l", leagueId).executeUpdate();
        entityManager.getEntityManager().createQuery(
                "delete from Account a where a.leagueId = :l and a.playerId = :p")
                .setParameter("l", leagueId).setParameter("p", BOT).executeUpdate();
        entityManager.clear();
        clock.setTo(DAY2);

        assertThat(changeUseCase.change(leagueId, DAY2)).isEqualTo(1);
        entityManager.flush();
        entityManager.clear();

        TradingDay dayOne = entityManager.getEntityManager().createQuery(
                        "select d from TradingDay d where d.leagueId = :l and d.dayNumber = 1",
                        TradingDay.class)
                .setParameter("l", leagueId).getSingleResult();
        assertThat(dayOne.isClosed()).isTrue();
        assertThat(ordersOf(leagueId, BOT)).isEmpty();
    }

    private long placeBot(long leagueId, long stockId, OrderSide side, long price,
            long quantity) {
        clock.setTo(STARTED_AT);
        return limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stockId,
                side, price, quantity)).orderId();
    }

    private LocalDateTime endsAt(long leagueId) {
        return entityManager.find(League.class, leagueId).getEndsAt();
    }

    private long tradeCount(long leagueId) {
        entityManager.flush();
        return entityManager.getEntityManager().createQuery(
                        "select count(t) from Trade t where t.leagueId = :l", Long.class)
                .setParameter("l", leagueId).getSingleResult();
    }

    private List<Order> ordersOf(long leagueId, long playerId) {
        entityManager.flush();
        return entityManager.getEntityManager().createQuery(
                        "select o from Order o where o.leagueId = :l and o.playerId = :p",
                        Order.class)
                .setParameter("l", leagueId).setParameter("p", playerId).getResultList();
    }

    private List<BotQuote> quotesOf(long leagueId) {
        entityManager.flush();
        entityManager.clear();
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

    /** 시작한 리그에 봇·사용자 자산, 종목(1일차 10,000원)과 bot_quote를 만들고 시각을 시작 시각으로 맞춘다. */
    private long league(int stockCount, String inviteCode) {
        clock.setTo(STARTED_AT);
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of(inviteCode), STARTED_AT.minusDays(1)));
        List<Player> players = LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                .mapToObj(memberId -> {
                    Player player = Player.enter(league.getId(), memberId,
                            STARTED_AT.minusDays(1));
                    player.completeListing(STARTED_AT.minusDays(1));
                    return entityManager.persist(player);
                })
                .toList();
        players.forEach(player -> entityManager.persist(
                Account.open(league.getId(), player.getId(), 100_000_000L)));
        league.start(players, STARTED_AT);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
        entityManager.persistAndFlush(league);

        long leagueId = league.getId();
        for (int i = 1; i <= stockCount; i++) {
            Stock stock = Stock.list(leagueId, 10_000L + i, StockName.of("종목" + i),
                    StockDescription.of("소개"), i);
            stock.open();
            long stockId = entityManager.persistAndGetId(stock, Long.class);
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
            entityManager.persist(BotQuote.open(leagueId, stockId, BOT, 10_000, STARTED_AT));
        }
        entityManager.persist(Account.open(leagueId, BOT, 75_000_000));
        entityManager.persist(Account.open(leagueId, USER, 100_000_000));
        stockIds(leagueId).forEach(stockId -> {
            entityManager.persist(Holding.allocate(leagueId, BOT, stockId, 250));
            entityManager.persist(Holding.allocate(leagueId, USER, stockId, 250));
        });
        entityManager.flush();
        return leagueId;
    }
}
