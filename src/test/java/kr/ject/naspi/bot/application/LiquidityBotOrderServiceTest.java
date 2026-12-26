package kr.ject.naspi.bot.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.bot.domain.LiquidityBotQuote;
import kr.ject.naspi.bot.domain.LiquidityBotSideAction;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.global.exception.NaspiBizException;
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
import kr.ject.naspi.order.domain.Order;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@DataJpaTest
@Import({LiquidityBotOrderService.class, AssetQueryService.class, LimitOrderTestConfig.class,
        StockTradingDayService.class, LiquidityBotOrderServiceTest.FixedClockConfig.class})
class LiquidityBotOrderServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final long BOT = 99L;
    private static final LiquidityBotQuote QUOTE = LiquidityBotQuote.opening();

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
    private LiquidityBotOrderService service;

    @MockitoSpyBean
    private LimitOrderService limitOrderService;

    @Autowired
    private AssetQueryService assetQueryService;

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("열린 주문이 없는 종목에 매수·매도 목표 수량으로 지정가 주문을 접수한다")
    void placesTargetBothSides() {
        long leagueId = league("AAAAAAA", 1_000_000, 30, 5);
        long stockId = stockIds(leagueId).getFirst();

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5, List.of());

        assertThat(supply.buyPlaced()).isEqualTo(18);
        assertThat(supply.sellPlaced()).isEqualTo(30);
        assertThat(open(leagueId)).extracting(OpenLimitOrder::side, OpenLimitOrder::price,
                        OpenLimitOrder::remainingQuantity)
                .containsExactly(
                        tuple(OrderSide.BUY, 9_900L, 18L),
                        tuple(OrderSide.SELL, 10_100L, 30L));
        assertThat(account(leagueId).getReservedDeposit()).isEqualTo(178_200);
        assertThat(holding(leagueId, stockId).getReservedQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("다른 종목 주문에 현금이 예약되어 사용 가능 현금이 부족하면 매수 수량을 줄인다")
    void shrinksByOrderableCash() {
        long leagueId = league("BBBBBBB", 1_000_000, 30, 5);
        List<Long> stocks = stockIds(leagueId);
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stocks.get(1),
                OrderSide.BUY, 9_900, 90));

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stocks.getFirst(), QUOTE, 5,
                List.of());

        assertThat(supply.buyTarget()).isEqualTo(18);
        assertThat(supply.buyPlaced()).isEqualTo(11);
    }

    @Test
    @DisplayName("매수할 현금이 부족해 보류해도 같은 종목 매도는 정상 접수한다")
    void holdsBuyOnlyWhenCashShort() {
        long leagueId = league("CCCCCCC", 54_999, 30, 5);
        long stockId = stockIds(leagueId).getFirst();

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5, List.of());

        assertThat(supply.buyPlaced()).isZero();
        assertThat(supply.sellPlaced()).isEqualTo(30);
        assertThat(open(leagueId)).extracting(OpenLimitOrder::side)
                .containsExactly(OrderSide.SELL);
    }

    @Test
    @DisplayName("보유 주식이 0주인 종목의 매도는 보류하고 매수는 정상 접수한다")
    void holdsSellOnlyWhenNoShares() {
        long leagueId = league("DDDDDDD", 1_000_000, 0, 5);
        long stockId = stockIds(leagueId).getFirst();

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5, List.of());

        assertThat(supply.sellTarget()).isZero();
        assertThat(supply.sellPlaced()).isZero();
        assertThat(supply.buyPlaced()).isEqualTo(18);
        assertThat(open(leagueId)).extracting(OpenLimitOrder::side)
                .containsExactly(OrderSide.BUY);
    }

    @Test
    @DisplayName("기존 주문의 가격과 잔량이 목표와 같으면 유지하고 다른 방향만 신규 제출한다")
    void keepsSideWithMatchingOpenOrder() {
        long leagueId = league("EEEEEEE", 1_000_000, 30, 5);
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                stockId, OrderSide.BUY, 9_900, 18)).orderId();

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5,
                open(leagueId));

        assertThat(supply.buyAction()).isEqualTo(LiquidityBotSideAction.Kind.KEEP);
        assertThat(supply.buyCanceled()).isZero();
        assertThat(supply.buyPlaced()).isZero();
        assertThat(supply.sellPlaced()).isEqualTo(30);
        assertThat(open(leagueId)).extracting(OpenLimitOrder::orderId, OpenLimitOrder::side)
                .contains(tuple(buyId, OrderSide.BUY))
                .hasSize(2);
    }

    @Test
    @DisplayName("부분 체결로 15주 남은 주문은 15주 취소 확인 후 목표 50주로 새로 제출한다")
    void replacesPartiallyFilledOrder() {
        long leagueId = league("GGGGGGG", 100_000_000, 100, 5);
        long stockId = stockIds(leagueId).getFirst();
        long user = 5_000L;
        entityManager.persist(Account.open(leagueId, user, 1_000_000));
        entityManager.persist(Holding.allocate(leagueId, user, stockId, 200));
        final long buyId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                stockId, OrderSide.BUY, 9_900, 50)).orderId();
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.SELL, 9_900, 35));
        assertThat(open(leagueId)).extracting(OpenLimitOrder::remainingQuantity)
                .containsExactly(15L);

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5,
                open(leagueId));
        entityManager.flush();
        entityManager.clear();

        assertThat(supply.buyAction()).isEqualTo(LiquidityBotSideAction.Kind.REPLACE);
        assertThat(supply.buyCanceled()).isEqualTo(15);
        assertThat(supply.buyPlaced()).isEqualTo(50);
        Order canceled = entityManager.find(Order.class, buyId);
        assertThat(canceled.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(canceled.filledQuantity()).isEqualTo(35);
        assertThat(canceled.canceledQuantity()).isEqualTo(15);
        assertThat(open(leagueId)).filteredOn(order -> order.side() == OrderSide.BUY)
                .singleElement().satisfies(order -> {
                    assertThat(order.orderId()).isNotEqualTo(buyId);
                    assertThat(order.remainingQuantity()).isEqualTo(50);
                });
        assertThat(account(leagueId).getReservedDeposit()).isEqualTo(9_900 * 50);
    }

    @Test
    @DisplayName("양방향 교체가 필요하면 양쪽 기존 주문을 모두 취소한 뒤 새 주문을 제출한다")
    void cancelsBothSidesBeforePlacing() {
        long leagueId = league("HHHHHHH", 1_000_000, 30, 5);
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                stockId, OrderSide.BUY, 9_800, 18)).orderId();
        final long sellId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                stockId, OrderSide.SELL, 10_200, 30)).orderId();
        List<OpenLimitOrder> openOrders = open(leagueId);
        clearInvocations(limitOrderService);

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5, openOrders);

        assertThat(supply.buyAction()).isEqualTo(LiquidityBotSideAction.Kind.REPLACE);
        assertThat(supply.sellAction()).isEqualTo(LiquidityBotSideAction.Kind.REPLACE);
        InOrder inOrder = inOrder(limitOrderService);
        inOrder.verify(limitOrderService).cancelOrder(leagueId, BOT, buyId);
        inOrder.verify(limitOrderService).cancelOrder(leagueId, BOT, sellId);
        inOrder.verify(limitOrderService, times(2)).placeLimitOrder(any());
        assertThat(open(leagueId)).extracting(OpenLimitOrder::side, OpenLimitOrder::price)
                .containsExactly(tuple(OrderSide.BUY, 9_900L), tuple(OrderSide.SELL, 10_100L));
    }

    @Test
    @DisplayName("취소로 해제된 예약 자산을 반영해 재산정한 수량으로 제출한다")
    void replanAfterReleaseUsesFreedCash() {
        long leagueId = league("IIIIIII", 99_000, 0, 1);
        long stockId = stockIds(leagueId).getFirst();
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stockId,
                OrderSide.BUY, 9_800, 10));
        assertThat(assetQueryService.getOrderableAsset(leagueId, BOT, stockId)
                .orderableDeposit()).isEqualTo(1_000);

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 1,
                open(leagueId));

        assertThat(supply.buyAction()).isEqualTo(LiquidityBotSideAction.Kind.REPLACE);
        assertThat(supply.buyTarget()).isEqualTo(9);
        assertThat(supply.buyPlaced()).isEqualTo(9);
        assertThat(open(leagueId)).singleElement().satisfies(order -> {
            assertThat(order.price()).isEqualTo(9_900);
            assertThat(order.remainingQuantity()).isEqualTo(9);
        });
    }

    @Test
    @DisplayName("목표 수량이 0주가 되면 기존 잔량을 취소하고 그 방향 제출을 보류한다")
    void cancelsAndHoldsWhenTargetZero() {
        long leagueId = league("JJJJJJJ", 9_900, 30, 5);
        long stockId = stockIds(leagueId).getFirst();
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stockId,
                OrderSide.BUY, 9_900, 1));

        LiquidityBotSupply supply = service.supply(leagueId, BOT, stockId, QUOTE, 5,
                open(leagueId));
        entityManager.flush();

        assertThat(supply.buyTarget()).isZero();
        assertThat(supply.buyAction()).isEqualTo(LiquidityBotSideAction.Kind.CANCEL_AND_HOLD);
        assertThat(supply.buyCanceled()).isEqualTo(1);
        assertThat(supply.buyPlaced()).isZero();
        assertThat(supply.sellPlaced()).isEqualTo(30);
        assertThat(open(leagueId)).extracting(OpenLimitOrder::side)
                .containsExactly(OrderSide.SELL);
        assertThat(account(leagueId).getReservedDeposit()).isZero();
    }

    @Test
    @DisplayName("취소 결과가 불명확하면 예외를 전파해 후속 신규 주문을 제출하지 않는다")
    void cancelExceptionPropagates() {
        long leagueId = league("KKKKKKK", 1_000_000, 30, 5);
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT,
                stockId, OrderSide.BUY, 9_800, 18)).orderId();
        List<OpenLimitOrder> stale = open(leagueId);
        limitOrderService.cancelOrder(leagueId, BOT, buyId);
        clearInvocations(limitOrderService);

        assertThatThrownBy(() -> service.supply(leagueId, BOT, stockId, QUOTE, 5, stale))
                .isInstanceOf(NaspiBizException.class);

        verify(limitOrderService, never()).placeLimitOrder(any());
    }

    @Test
    @DisplayName("한 방향이 보류돼도 예외 없이 처리되어 같은 트랜잭션의 다른 주문은 유지된다")
    void holdDoesNotRollback() {
        long leagueId = league("FFFFFFF", 400_000, 30, 3);
        List<Long> stocks = stockIds(leagueId);
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stocks.get(2),
                OrderSide.BUY, 9_900, 40));

        LiquidityBotSupply first = service.supply(leagueId, BOT, stocks.get(0), QUOTE, 3,
                List.of());
        LiquidityBotSupply second = service.supply(leagueId, BOT, stocks.get(1), QUOTE, 3,
                List.of());

        assertThat(first.buyTarget()).isPositive();
        assertThat(first.buyPlaced()).isZero();
        assertThat(second.buyPlaced()).isZero();
        assertThat(first.sellPlaced()).isEqualTo(30);
        assertThat(second.sellPlaced()).isEqualTo(30);
        entityManager.flush();
        assertThat(open(leagueId)).hasSize(3);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("봇 주문 공급은 트랜잭션 밖에서 호출할 수 없다")
    void requiresTransaction() {
        assertThatThrownBy(() -> service.supply(1L, BOT, 1L, QUOTE, 3, List.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private List<OpenLimitOrder> open(long leagueId) {
        return orderQueryService.findOpenLimitOrders(leagueId, BOT);
    }

    private Account account(long leagueId) {
        return entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult();
    }

    private Holding holding(long leagueId, long stockId) {
        return entityManager.getEntityManager().createQuery(
                        "select h from Holding h where h.leagueId = :l and h.playerId = :p"
                                + " and h.stockId = :s", Holding.class)
                .setParameter("l", leagueId).setParameter("p", BOT).setParameter("s", stockId)
                .getSingleResult();
    }

    private List<Long> stockIds(long leagueId) {
        return entityManager.getEntityManager()
                .createQuery("select s.id from Stock s where s.leagueId = :l order by s.id",
                        Long.class)
                .setParameter("l", leagueId).getResultList();
    }

    /** 시작된 리그에 종목 stockCount개를 상장·개시하고, 봇에게 현금과 종목별 보유 수량을 준다. */
    private long league(String inviteCode, long cash, long holdingQuantity, int stockCount) {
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
        entityManager.persist(Account.open(leagueId, BOT, cash));
        for (int i = 1; i <= stockCount; i++) {
            Stock stock = Stock.list(leagueId, BOT * 100 + i, StockName.of("종목" + i),
                    StockDescription.of("소개"), i);
            stock.open();
            long stockId = entityManager.persistAndGetId(stock, Long.class);
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
            if (holdingQuantity > 0) {
                entityManager.persist(Holding.allocate(leagueId, BOT, stockId, holdingQuantity));
            }
        }
        entityManager.flush();
        return leagueId;
    }
}
