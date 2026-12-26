package kr.ject.naspi.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.application.AssetReservationService;
import kr.ject.naspi.asset.application.AssetSettlementService;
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
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.order.domain.CancelReason;
import kr.ject.naspi.order.domain.Order;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import kr.ject.naspi.order.domain.Trade;
import kr.ject.naspi.order.domain.TradeRepository;
import kr.ject.naspi.order.domain.TradeTotal;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * 접수 순서(락 → 상·하한가 → 예약 → 매칭 → 정산)를 실제 asset·league·market 서비스와 함께 확인한다.
 * 매칭·예약·정산 규칙 자체는 각 도메인 테스트가 검증한다.
 */
@ActiveProfiles("test")
@DataJpaTest
@RecordApplicationEvents
@Import({LimitOrderService.class, OrderExecutionSupport.class, OpenOrderClosingService.class,
        LeagueTradingService.class, LeagueQueryService.class, StockQueryService.class,
        StockExecutionService.class, StockTradingDayService.class, LocalStockSnapshotCache.class,
        AssetReservationService.class, AssetSettlementService.class,
        LimitOrderServiceTest.FixedClockConfig.class})
class LimitOrderServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final long LISTER = 1L;
    private static final long SELLER = 20L;
    private static final long BUYER = 30L;
    private static final long ENDED_LEAGUE_BUYER = 31L;
    private static final int TRADING_DAY = 1;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        Clock clock() {
            return new SettableClock(NOW);
        }
    }

    /** 테스트가 현재 시각을 옮길 수 있는 시계. */
    static class SettableClock extends Clock {

        private Instant instant;

        SettableClock(LocalDateTime at) {
            set(at);
        }

        void set(LocalDateTime at) {
            this.instant = at.atZone(ClockConfig.KST).toInstant();
        }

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
            return instant;
        }
    }

    @MockitoBean
    private MemberService memberService;

    @Autowired
    private LimitOrderService service;

    @Autowired
    private OpenOrderClosingService openOrderClosingService;

    @Autowired
    private Clock clock;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private TradeRepository tradeRepository;

    @Autowired
    private StockTradingDayService stockTradingDayService;

    private long leagueId;
    private long stockId;

    @BeforeEach
    void setUp() {
        setClock(NOW);
        leagueId = startedLeague().getId();
        Stock stock = Stock.list(leagueId, LISTER, StockName.of("종목"),
                StockDescription.of("소개"), 1);
        stock.open();
        stockId = entityManager.persistAndGetId(stock, Long.class);
        entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
        for (long player : new long[] {LISTER, SELLER, BUYER}) {
            entityManager.persist(Account.open(leagueId, player, 1_000_000));
            entityManager.persist(Holding.allocate(leagueId, player, stockId,
                    player == LISTER ? 3_000 : player == SELLER ? 100 : 0));
        }
        entityManager.flush();
    }

    @Test
    @DisplayName("매수 지정가 주문은 가격 × 수량만큼 현금을 예약하고 미체결 잔량은 대기 주문으로 남는다")
    void buyOrderReservesCashAndRests() {
        PlacedOrder placed = place(BUYER, OrderSide.BUY, 9_000, 10);

        assertThat(placed.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(placed.remainingQuantity()).isEqualTo(10);
        Order saved = entityManager.find(Order.class, placed.orderId());
        assertThat(saved.getReservedPrice()).isEqualTo(9_000);
        assertThat(saved.getTradingDay()).isEqualTo(TRADING_DAY);
        assertThat(saved.getOrderedAt()).isEqualTo(NOW);
        assertThat(account(BUYER).getReservedDeposit()).isEqualTo(90_000);
        assertThat(events.stream(TradeExecuted.class)).isEmpty();
    }

    @Test
    @DisplayName("매도 지정가 주문은 주문 수량만큼 주식을 예약한다")
    void sellOrderReservesStock() {
        place(SELLER, OrderSide.SELL, 11_000, 30);

        assertThat(holding(SELLER).getReservedQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("당일 상·하한가 범위 밖 가격은 접수를 거절하고 상·하한가 가격은 접수한다")
    void priceLimit() {
        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 13_100, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_PRICE_OUT_OF_LIMIT);
        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 6_900, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_PRICE_OUT_OF_LIMIT);

        assertThat(place(BUYER, OrderSide.BUY, 13_000, 1).status()).isEqualTo(OrderStatus.PENDING);
        assertThat(place(BUYER, OrderSide.BUY, 7_000, 1).status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("주문 가능 현금이 부족하면 접수를 거절한다")
    void rejectInsufficientDeposit() {
        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 10_000, 101))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_DEPOSIT);
    }

    @Test
    @DisplayName("매도 가능 수량이 부족하면 접수를 거절한다")
    void rejectInsufficientQuantity() {
        assertThatThrownBy(() -> place(SELLER, OrderSide.SELL, 10_000, 101))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_QUANTITY);
    }

    @Test
    @DisplayName("거래 가능 상태가 아닌 리그에서는 접수를 거절한다")
    void rejectNotTradableLeague() {
        League waiting = entityManager.persistAndFlush(League.create(
                LeagueName.of("대기실"), InviteCode.of("BBBBBBB"), NOW.minusDays(1)));

        assertThatThrownBy(() -> service.placeLimitOrder(new PlaceLimitOrder(
                waiting.getId(), BUYER, stockId, OrderSide.BUY, 9_000, 1)))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_NOT_TRADABLE);
    }

    @Test
    @DisplayName("종료 상태에서는 지정가 주문을 접수하지 않고 자산도 예약하지 않는다")
    void rejectAfterLeagueEnd() {
        League ended = startedLeagueAt("DDDDDDD", NOW.minusDays(8));
        ended.end(ended.getEndsAt());
        entityManager.flush();
        entityManager.persist(Account.open(ended.getId(), ENDED_LEAGUE_BUYER, 1_000_000));
        entityManager.flush();

        assertThatThrownBy(() -> service.placeLimitOrder(new PlaceLimitOrder(
                ended.getId(), BUYER, stockId, OrderSide.BUY, 9_000, 1)))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED);

        Long orders = entityManager.getEntityManager()
                .createQuery("select count(o) from Order o where o.leagueId = :l", Long.class)
                .setParameter("l", ended.getId()).getSingleResult();
        assertThat(orders).isZero();
        Account endedAccount = entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", ended.getId())
                .setParameter("p", ENDED_LEAGUE_BUYER).getSingleResult();
        assertThat(endedAccount.getReservedDeposit()).isZero();
    }

    @Test
    @DisplayName("체결되면 정산과 같은 트랜잭션에서 체결 기록을 남긴다")
    void recordsTradeOnExecution() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 12_000, 4);

        List<Trade> trades = entityManager.getEntityManager()
                .createQuery("select t from Trade t where t.leagueId = :l", Trade.class)
                .setParameter("l", leagueId).getResultList();
        assertThat(trades).hasSize(1);
        Trade trade = trades.get(0);
        assertThat(trade.getSellOrderId()).isEqualTo(sell.orderId());
        assertThat(trade.getBuyOrderId()).isEqualTo(buy.orderId());
        assertThat(trade.getBuyerPlayerId()).isEqualTo(BUYER);
        assertThat(trade.getSellerPlayerId()).isEqualTo(SELLER);
        assertThat(trade.getStockId()).isEqualTo(stockId);
        assertThat(trade.getTradingDay()).isEqualTo(TRADING_DAY);
        assertThat(trade.getPrice()).isEqualTo(11_000);
        assertThat(trade.getQuantity()).isEqualTo(4);
        assertThat(trade.getAmount()).isEqualTo(44_000);
        assertThat(trade.getExecutedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("체결 없이 대기만 하는 주문은 체결 기록을 남기지 않는다")
    void noTradeWithoutExecution() {
        place(BUYER, OrderSide.BUY, 9_000, 10);

        Long count = entityManager.getEntityManager()
                .createQuery("select count(t) from Trade t", Long.class).getSingleResult();
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("거래일은 09:00 정각 이전에는 이전 거래일, 09:00:00부터는 새 거래일이다")
    void tradingDayChangesAtNine() {
        // 리그 시작은 11-15 10:00이므로 1일차는 11-16 09:00 직전까지이고 2일차는 11-16 09:00:00에 시작한다.
        setClock(LocalDateTime.of(2026, 11, 16, 8, 59, 59, 999_000_000));
        PlacedOrder before = place(BUYER, OrderSide.BUY, 9_000, 1);
        changeToDay2();
        setClock(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        PlacedOrder after = place(BUYER, OrderSide.BUY, 9_000, 1);

        assertThat(entityManager.find(Order.class, before.orderId()).getTradingDay()).isEqualTo(1);
        assertThat(entityManager.find(Order.class, after.orderId()).getTradingDay()).isEqualTo(2);
    }

    @Test
    @DisplayName("거래일 번호는 거래 가능 판정 시각 기준으로 정해 접수 시각과 같은 순간을 가리킨다")
    void tradingDayMatchesOrderedAt() {
        changeToDay2();
        setClock(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        PlacedOrder placed = place(BUYER, OrderSide.BUY, 9_000, 1);

        Order saved = entityManager.find(Order.class, placed.orderId());
        assertThat(saved.getOrderedAt()).isEqualTo(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        assertThat(saved.getTradingDay()).isEqualTo(2);
    }

    @Test
    @DisplayName("종료 상태에서는 미체결 주문을 취소할 수 없다")
    void rejectCancelAfterLeagueEnd() {
        League ended = startedLeagueAt("DDDDDDD", NOW.minusDays(8));
        ended.end(ended.getEndsAt());
        entityManager.flush();

        assertThatThrownBy(() -> service.cancelOrder(ended.getId(), BUYER, 1L))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    @Test
    @DisplayName("접수 시각과 체결 시각은 거래 가능 판정 시각과 같다")
    void orderAndExecutionTimeEqualsTradableCheckTime() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 12_000, 4);

        assertThat(entityManager.find(Order.class, sell.orderId()).getOrderedAt()).isEqualTo(NOW);
        assertThat(entityManager.find(Order.class, buy.orderId()).getOrderedAt()).isEqualTo(NOW);
        assertThat(events.stream(TradeExecuted.class).toList())
                .extracting(TradeExecuted::executedAt).containsExactly(NOW);
    }

    @Test
    @DisplayName("리그에 없는 종목은 접수를 거절한다")
    void rejectUnknownStock() {
        assertThatThrownBy(() -> service.placeLimitOrder(new PlaceLimitOrder(
                leagueId, BUYER, 9_999L, OrderSide.BUY, 9_000, 1)))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.STOCK_NOT_FOUND);
    }

    @Test
    @DisplayName("접수 직후 매칭되어 체결가는 먼저 대기하던 주문의 가격이고 체결은 정산되어 이벤트로 발행된다")
    void matchImmediatelyAtRestingPrice() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);

        PlacedOrder buy = place(BUYER, OrderSide.BUY, 12_000, 4);

        assertThat(buy.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(entityManager.find(Order.class, sell.orderId()).getStatus())
                .isEqualTo(OrderStatus.PARTIALLY_FILLED);
        List<TradeExecuted> trades = events.stream(TradeExecuted.class).toList();
        assertThat(trades).hasSize(1);
        assertThat(trades.get(0).price()).isEqualTo(11_000);
        assertThat(trades.get(0).quantity()).isEqualTo(4);
        assertThat(trades.get(0).buyOrderId()).isEqualTo(buy.orderId());
        assertThat(trades.get(0).sellOrderId()).isEqualTo(sell.orderId());

        // 매수자는 체결가로 정산되고, 예약 기준 가격(12,000)과의 차액은 해제된다.
        assertThat(account(BUYER).getDeposit()).isEqualTo(1_000_000 - 44_000);
        assertThat(account(BUYER).getReservedDeposit()).isZero();
        assertThat(holding(BUYER).getQuantity()).isEqualTo(4);
        assertThat(account(SELLER).getDeposit()).isEqualTo(1_000_000 + 44_000);
        assertThat(holding(SELLER).getQuantity()).isEqualTo(96);
        assertThat(holding(SELLER).getReservedQuantity()).isEqualTo(6);
        assertThat(entityManager.find(Order.class, buy.orderId()).getCancelReason()).isNull();
        assertThat(entityManager.find(Order.class, sell.orderId()).getCancelReason()).isNull();
    }

    @Test
    @DisplayName("신규 주문 1건으로 대기 주문이 여러 건 체결되면 체결된 대기 주문마다 대기 주문 주인을 담은 체결 이벤트를 발행한다")
    void publishTradeExecutedPerRestingOrder() {
        PlacedOrder first = place(SELLER, OrderSide.SELL, 11_000, 2);
        PlacedOrder second = place(LISTER, OrderSide.SELL, 11_100, 3);
        PlacedOrder third = place(SELLER, OrderSide.SELL, 11_200, 1);

        place(BUYER, OrderSide.BUY, 11_200, 6);

        List<TradeExecuted> trades = events.stream(TradeExecuted.class).toList();
        assertThat(trades).extracting(TradeExecuted::sellOrderId)
                .containsExactly(first.orderId(), second.orderId(), third.orderId());
        assertThat(trades).extracting(TradeExecuted::buyResting).containsOnly(false);
        assertThat(trades).extracting(TradeExecuted::restingPlayerId)
                .containsExactly(SELLER, LISTER, SELLER);
    }

    @Test
    @DisplayName("지정가 주문을 접수하면 주문한 플레이어의 접수 이벤트를 발행한다")
    void publishOrderPlaced() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);

        assertThat(events.stream(OrderPlaced.class))
                .containsExactly(new OrderPlaced(leagueId, stockId, sell.orderId(), SELLER));
    }

    @Test
    @DisplayName("미체결 주문을 취소하면 주문한 플레이어의 취소 이벤트를 사유와 함께 발행한다")
    void publishOrderCanceled() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 3);

        service.cancelOrder(leagueId, BUYER, buy.orderId());

        assertThat(events.stream(OrderCanceled.class)).containsExactly(new OrderCanceled(
                leagueId, stockId, buy.orderId(), BUYER, CancelReason.USER_REQUESTED));
    }

    @Test
    @DisplayName("거래일 변경으로 만료된 주문도 만료 사유로 취소 이벤트를 발행한다")
    void publishOrderCanceledOnExpiry() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 3);

        openOrderClosingService.expireTradingDay(leagueId, TRADING_DAY, NOW.plusDays(1));

        assertThat(events.stream(OrderCanceled.class)).containsExactly(new OrderCanceled(
                leagueId, stockId, buy.orderId(), BUYER, CancelReason.TRADING_DAY_EXPIRED));
    }

    @Test
    @DisplayName("상장자가 탈퇴해도 그 종목은 다른 참여자끼리 계속 매수·매도해 체결할 수 있다")
    void tradeStockOfWithdrawnLister() {
        Account lister = account(LISTER);
        lister.discardForWithdrawal();
        entityManager.flush();
        entityManager.clear();

        PlacedOrder sell = place(SELLER, OrderSide.SELL, 10_500, 5);
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 10_500, 5);

        assertThat(sell.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(buy.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(entityManager.find(Order.class, sell.orderId()).getStatus())
                .isEqualTo(OrderStatus.FILLED);
        assertThat(holding(BUYER).getQuantity()).isEqualTo(5);
        assertThat(holding(SELLER).getQuantity()).isEqualTo(95);
        // 탈퇴한 상장자의 보유분은 그대로 남는다.
        assertThat(holding(LISTER).getQuantity()).isEqualTo(3_000);
    }

    @Test
    @DisplayName("일부만 체결되면 부분 체결 상태로 미체결 잔량이 대기 주문으로 남는다")
    void partiallyFilledRests() {
        place(SELLER, OrderSide.SELL, 11_000, 3);

        PlacedOrder buy = place(BUYER, OrderSide.BUY, 11_000, 10);

        assertThat(buy.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(buy.remainingQuantity()).isEqualTo(7);
        assertThat(account(BUYER).getReservedDeposit()).isEqualTo(77_000);
        assertThat(entityManager.find(Order.class, buy.orderId()).getCancelReason()).isNull();
    }

    @Test
    @DisplayName("지정가 자전거래 차례가 되면 신규 주문은 대기하고 잔량의 현금 예약이 유지되며 기존 대기 주문도 유지된다")
    void limitSelfTradeKeepsReservation() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);

        PlacedOrder buy = place(SELLER, OrderSide.BUY, 11_000, 5);

        assertThat(buy.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(buy.remainingQuantity()).isEqualTo(5);
        assertThat(account(SELLER).getReservedDeposit()).isEqualTo(55_000);
        assertThat(entityManager.find(Order.class, sell.orderId()).getStatus())
                .isEqualTo(OrderStatus.PENDING);
        assertThat(entityManager.find(Order.class, buy.orderId()).getCancelReason()).isNull();
        assertThat(events.stream(TradeExecuted.class)).isEmpty();
    }

    @Test
    @DisplayName("지정가 매도가 본인 매수 주문을 만나면 매도 잔량은 대기하고 주식 예약이 유지된다")
    void limitSelfTradeSellKeepsStockReservation() {
        place(SELLER, OrderSide.BUY, 11_000, 5);

        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 5);

        assertThat(sell.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(sell.remainingQuantity()).isEqualTo(5);
        assertThat(holding(SELLER).getReservedQuantity()).isEqualTo(5);
        assertThat(events.stream(TradeExecuted.class)).isEmpty();
    }

    @Test
    @DisplayName("자전거래로 대기한 지정가 잔량은 이후 다른 참여자의 신규 주문과 체결된다")
    void restingSelfTradeOrderFillsWithOthers() {
        place(SELLER, OrderSide.SELL, 11_000, 10);
        PlacedOrder selfBuy = place(SELLER, OrderSide.BUY, 11_000, 5);

        PlacedOrder otherSell = place(LISTER, OrderSide.SELL, 11_000, 5);

        assertThat(otherSell.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(entityManager.find(Order.class, selfBuy.orderId()).getStatus())
                .isEqualTo(OrderStatus.FILLED);
        assertThat(account(SELLER).getReservedDeposit()).isZero();
    }

    @Test
    @DisplayName("매수 주문을 취소하면 미체결 잔여 수량에 묶인 현금 예약이 해제된다")
    void cancelBuyReleasesCash() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);

        CanceledOrder canceled = cancel(BUYER, buy.orderId());

        assertThat(canceled.canceledQuantity()).isEqualTo(10);
        assertThat(canceled.filledQuantity()).isZero();
        assertThat(entityManager.find(Order.class, buy.orderId()).getStatus())
                .isEqualTo(OrderStatus.CANCELED);
        assertThat(account(BUYER).getReservedDeposit()).isZero();
        assertThat(account(BUYER).getDeposit()).isEqualTo(1_000_000);
        Order order = entityManager.find(Order.class, buy.orderId());
        assertThat(order.getCancelReason()).isEqualTo(CancelReason.USER_REQUESTED);
        assertThat(order.getCanceledAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("직접 취소의 취소 일시는 접수 시각이 아니라 취소 요청을 거래 가능으로 판정한 시각이다")
    void cancelRecordsJudgedTime() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);
        setClock(NOW.plusMinutes(30));

        cancel(BUYER, buy.orderId());

        Order order = entityManager.find(Order.class, buy.orderId());
        assertThat(order.getCanceledAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(order.getOrderedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("부분 체결된 주문을 취소하면 이미 체결된 부분은 유지되고 미체결 잔여 수량의 예약만 해제된다")
    void cancelPartiallyFilledKeepsFilledPart() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);
        place(BUYER, OrderSide.BUY, 11_000, 3);

        CanceledOrder canceled = cancel(SELLER, sell.orderId());

        assertThat(canceled.filledQuantity()).isEqualTo(3);
        assertThat(canceled.canceledQuantity()).isEqualTo(7);
        assertThat(holding(SELLER).getQuantity()).isEqualTo(97);
        assertThat(holding(SELLER).getReservedQuantity()).isZero();
        assertThat(account(SELLER).getDeposit()).isEqualTo(1_000_000 + 33_000);
        assertThat(holding(BUYER).getQuantity()).isEqualTo(3);
        Order order = entityManager.find(Order.class, sell.orderId());
        assertThat(order.getCancelReason()).isEqualTo(CancelReason.USER_REQUESTED);
        assertThat(order.getRemainingQuantity()).isEqualTo(7);
    }

    @Test
    @DisplayName("취소된 주문은 호가창에서 빠져 이후 주문과 체결되지 않는다")
    void canceledOrderNoLongerMatches() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 10);
        cancel(SELLER, sell.orderId());

        PlacedOrder buy = place(BUYER, OrderSide.BUY, 11_000, 10);

        assertThat(buy.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(events.stream(TradeExecuted.class)).isEmpty();
    }

    @Test
    @DisplayName("주문을 취소하고 같은 가격으로 다시 넣으면 새 접수 시각 기준이므로 먼저 대기하던 다른 주문보다 뒤에 체결된다")
    void reorderedOrderLosesTimePriority() {
        PlacedOrder original = place(SELLER, OrderSide.SELL, 11_000, 10);
        PlacedOrder other = place(LISTER, OrderSide.SELL, 11_000, 10);
        cancel(SELLER, original.orderId());
        PlacedOrder reordered = place(SELLER, OrderSide.SELL, 11_000, 10);

        place(BUYER, OrderSide.BUY, 11_000, 10);

        // 취소 전이었다면 original이 other보다 먼저 접수되어 먼저 체결된다. 재주문은 새 주문이라 가장 뒤에 선다.
        assertThat(reordered.orderId()).isGreaterThan(other.orderId());
        assertThat(entityManager.find(Order.class, other.orderId()).getStatus())
                .isEqualTo(OrderStatus.FILLED);
        assertThat(entityManager.find(Order.class, reordered.orderId()).getStatus())
                .isEqualTo(OrderStatus.PENDING);
        assertThat(entityManager.find(Order.class, original.orderId()).getStatus())
                .isEqualTo(OrderStatus.CANCELED);
    }

    @Test
    @DisplayName("본인 주문이 아니면 취소할 수 없고 주문은 그대로 남는다")
    void rejectCancelOfOthersOrder() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);

        assertThatThrownBy(() -> cancel(SELLER, buy.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_FOUND);
        assertThat(entityManager.find(Order.class, buy.orderId()).getStatus())
                .isEqualTo(OrderStatus.PENDING);
        assertThat(account(BUYER).getReservedDeposit()).isEqualTo(90_000);
    }

    @Test
    @DisplayName("요청한 리그의 주문이 아니거나 없는 주문은 취소할 수 없다")
    void rejectCancelOfUnknownOrder() {
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);
        League other = startedLeague("CCCCCCC");

        assertThatThrownBy(() -> service.cancelOrder(other.getId(), BUYER, buy.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_FOUND);
        assertThatThrownBy(() -> cancel(BUYER, 9_999L))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    @DisplayName("체결 완료되었거나 이미 취소된 주문은 취소할 수 없고 예약이 두 번 해제되지 않는다")
    void rejectCancelOfClosedOrder() {
        PlacedOrder sell = place(SELLER, OrderSide.SELL, 11_000, 5);
        PlacedOrder filled = place(BUYER, OrderSide.BUY, 11_000, 5);
        PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);
        cancel(BUYER, buy.orderId());

        assertThatThrownBy(() -> cancel(BUYER, filled.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_ORDER_STATUS_TRANSITION);
        assertThatThrownBy(() -> cancel(SELLER, sell.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_ORDER_STATUS_TRANSITION);
        assertThatThrownBy(() -> cancel(BUYER, buy.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_ORDER_STATUS_TRANSITION);
        assertThat(account(BUYER).getReservedDeposit()).isZero();
        Order order = entityManager.find(Order.class, buy.orderId());
        assertThat(order.getCancelReason()).isEqualTo(CancelReason.USER_REQUESTED);
        assertThat(order.getCanceledAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("거래일 변경으로 만료된 주문은 취소할 수 없다")
    void cancelExpiredRejected() {
        final PlacedOrder buy = place(BUYER, OrderSide.BUY, 9_000, 10);
        openOrderClosingService.expireTradingDay(leagueId, TRADING_DAY,
                LocalDateTime.of(2026, 11, 16, 9, 0));
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> cancel(BUYER, buy.orderId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_ORDER_STATUS_TRANSITION);
        assertThat(entityManager.find(Order.class, buy.orderId()).getStatus())
                .isEqualTo(OrderStatus.EXPIRED);
        assertThat(account(BUYER).getReservedDeposit()).isZero();
    }

    @Test
    @DisplayName("거래 가능 상태가 아닌 리그에서는 취소를 거절한다")
    void rejectCancelInNotTradableLeague() {
        League waiting = entityManager.persistAndFlush(League.create(
                LeagueName.of("대기실"), InviteCode.of("BBBBBBB"), NOW.minusDays(1)));

        assertThatThrownBy(() -> service.cancelOrder(waiting.getId(), BUYER, 1L))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_NOT_TRADABLE);
    }

    @Test
    @DisplayName("지정가 체결 시 종목 현재가는 체결가, 거래일 거래량은 체결 수량만큼 늘어난다")
    void tradeUpdatesCurrentPriceAndVolume() {
        place(SELLER, OrderSide.SELL, 10_500, 3);
        place(BUYER, OrderSide.BUY, 10_500, 5);

        assertThat(currentPrice()).isEqualTo(10_500);
        assertThat(volume(TRADING_DAY)).isEqualTo(3);
    }

    @Test
    @DisplayName("한 주문이 여러 가격에 체결되면 마지막 체결가가 현재가가 되고 거래량은 모든 체결 수량의 합이다")
    void multipleFillsLeaveLastPrice() {
        place(SELLER, OrderSide.SELL, 10_100, 2);
        place(SELLER, OrderSide.SELL, 10_200, 2);
        place(BUYER, OrderSide.BUY, 10_200, 4);

        assertThat(currentPrice()).isEqualTo(10_200);
        assertThat(volume(TRADING_DAY)).isEqualTo(4);
    }

    @Test
    @DisplayName("체결이 없으면 현재가와 거래량은 바뀌지 않는다")
    void noTradeKeepsPrice() {
        place(BUYER, OrderSide.BUY, 9_000, 10);
        place(SELLER, OrderSide.SELL, 11_000, 10);

        assertThat(currentPrice()).isEqualTo(10_000);
        assertThat(volume(TRADING_DAY)).isZero();
    }

    @Test
    @DisplayName("거래량은 같은 거래일 체결 기록의 수량 합계와 같다")
    void volumeMatchesTradeTotal() {
        place(SELLER, OrderSide.SELL, 10_100, 3);
        place(SELLER, OrderSide.SELL, 10_300, 4);
        place(BUYER, OrderSide.BUY, 10_300, 5);
        place(BUYER, OrderSide.BUY, 10_300, 1);
        place(BUYER, OrderSide.BUY, 10_000, 2);

        TradeTotal total = tradeRepository.sumByStockIdAndTradingDay(stockId, TRADING_DAY);
        assertThat(total.quantity()).isEqualTo(6);
        assertThat(volume(TRADING_DAY)).isEqualTo(total.quantity());
    }

    @Test
    @DisplayName("지정가 자전거래로 멈춘 잔량은 거래량에 들어가지 않고 체결된 수량만 합산된다")
    void limitSelfTradeRestingNoVolume() {
        place(LISTER, OrderSide.SELL, 10_400, 1);
        place(SELLER, OrderSide.SELL, 10_500, 2);

        PlacedOrder buy = place(SELLER, OrderSide.BUY, 10_500, 5);

        assertThat(buy.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(buy.remainingQuantity()).isEqualTo(4);
        assertThat(currentPrice()).isEqualTo(10_400);
        assertThat(volume(TRADING_DAY)).isEqualTo(1);
    }

    @Test
    @DisplayName("09:00 이후 접수된 주문의 체결은 새 거래일 거래량에 합산된다")
    void volumeUsesOrderTradingDay() {
        setClock(LocalDateTime.of(2026, 11, 16, 8, 59, 59));
        place(SELLER, OrderSide.SELL, 10_000, 2);
        place(BUYER, OrderSide.BUY, 10_000, 2);
        changeToDay2();
        setClock(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        place(SELLER, OrderSide.SELL, 10_000, 3);
        place(BUYER, OrderSide.BUY, 10_000, 3);

        assertThat(volume(1)).isEqualTo(2);
        assertThat(volume(2)).isEqualTo(3);
    }

    @Test
    @DisplayName("주문 가격은 그 거래일 기준가의 ±30% 범위만 접수된다")
    void priceLimitUsesTradingDayBase() {
        // 1일차 11,000 체결 -> 2일차 기준가 11,000 (7,700~14,300)
        place(SELLER, OrderSide.SELL, 11_000, 1);
        place(BUYER, OrderSide.BUY, 11_000, 1);
        changeToDay2();
        setClock(LocalDateTime.of(2026, 11, 16, 9, 0, 0));

        place(BUYER, OrderSide.BUY, 14_300, 1);
        place(BUYER, OrderSide.BUY, 7_700, 1);
        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 14_400, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_PRICE_OUT_OF_LIMIT);
        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 7_600, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_PRICE_OUT_OF_LIMIT);
    }

    @Test
    @DisplayName("09:00 이후 전환 처리 전 지정가 주문은 거절되고 자산은 예약되지 않는다")
    void rejectOrderBeforeChange() {
        setClock(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        long cash = account(BUYER).getDeposit();

        assertThatThrownBy(() -> place(BUYER, OrderSide.BUY, 9_000, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TRADING_DAY_CHANGE_PENDING);

        assertThat(entityManager.getEntityManager().createQuery(
                "select count(o) from Order o", Long.class).getSingleResult()).isZero();
        assertThat(account(BUYER).getDeposit()).isEqualTo(cash);
        assertThat(account(BUYER).getReservedDeposit()).isZero();
    }

    /** 09:00 전환을 반영한다: 1일차를 마감하고 종목 시세를 2일차로 넘긴다. */
    private void changeToDay2() {
        entityManager.getEntityManager().createQuery(
                "select t from TradingDay t where t.leagueId = :l and t.dayNumber = 1",
                TradingDay.class).setParameter("l", leagueId).getSingleResult()
                .close(LocalDateTime.of(2026, 11, 16, 9, 0, 0));
        stockTradingDayService.changeTradingDay(leagueId, 1);
        entityManager.flush();
        entityManager.clear();
    }

    private CanceledOrder cancel(long playerId, long orderId) {
        CanceledOrder canceled = service.cancelOrder(leagueId, playerId, orderId);
        entityManager.flush();
        entityManager.clear();
        return canceled;
    }

    private PlacedOrder place(long playerId, OrderSide side, long price, long quantity) {
        PlacedOrder placed = service.placeLimitOrder(new PlaceLimitOrder(
                leagueId, playerId, stockId, side, price, quantity));
        entityManager.flush();
        entityManager.clear();
        return placed;
    }

    private long currentPrice() {
        return entityManager.find(Stock.class, stockId).getCurrentPrice();
    }

    private long volume(int tradingDay) {
        return entityManager.getEntityManager().createQuery(
                        "select d.volume from StockDailyPrice d "
                                + "where d.stockId = :s and d.tradingDay = :d", Long.class)
                .setParameter("s", stockId).setParameter("d", tradingDay).getSingleResult();
    }

    private Account account(long playerId) {
        return entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", leagueId).setParameter("p", playerId).getSingleResult();
    }

    private Holding holding(long playerId) {
        return entityManager.getEntityManager().createQuery(
                        "select h from Holding h where h.leagueId = :l and h.playerId = :p",
                        Holding.class)
                .setParameter("l", leagueId).setParameter("p", playerId).getSingleResult();
    }

    private void setClock(LocalDateTime at) {
        ((SettableClock) clock).set(at);
    }

    private League startedLeague() {
        return startedLeague("AAAAAAA");
    }

    private League startedLeague(String inviteCode) {
        return startedLeagueAt(inviteCode, NOW);
    }

    private League startedLeagueAt(String inviteCode, LocalDateTime startedAt) {
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of(inviteCode), startedAt.minusDays(1)));
        List<Player> players = LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                .mapToObj(memberId -> {
                    Player player = Player.enter(league.getId(), memberId, startedAt.minusDays(1));
                    player.completeListing(startedAt.minusDays(1));
                    return player;
                })
                .toList();
        league.start(players, startedAt);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
        return entityManager.persistAndFlush(league);
    }
}
