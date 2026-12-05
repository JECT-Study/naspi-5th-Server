package kr.ject.naspi.bot.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.bot.domain.BotQuote;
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
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.order.application.LimitOrderService;
import kr.ject.naspi.order.application.LimitOrderTestConfig;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.OrderQueryService;
import kr.ject.naspi.order.application.PlaceLimitOrder;
import kr.ject.naspi.order.application.TradeQueryService;
import kr.ject.naspi.order.domain.Execution;
import kr.ject.naspi.order.domain.Order;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import kr.ject.naspi.order.domain.Trade;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;

@ActiveProfiles("test")
@DataJpaTest
@Import({LiquidityBotRunService.class, LiquidityBotOrderService.class, AssetQueryService.class,
        LimitOrderTestConfig.class, StockTradingDayService.class, LeagueQueryService.class,
        LeagueTradingService.class, StockQueryService.class, LocalStockSnapshotCache.class,
        TradeQueryService.class,
        LiquidityBotRunServiceTest.MutableClockConfig.class})
class LiquidityBotRunServiceTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final long BOT = 99L;

    /** 테스트가 시각을 옮길 수 있는 Clock. */
    static class MutableClock extends Clock {

        private Instant instant = START.atZone(ClockConfig.KST).toInstant();

        void set(LocalDateTime time) {
            this.instant = time.atZone(ClockConfig.KST).toInstant();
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

    @TestConfiguration
    static class MutableClockConfig {

        @Bean
        MutableClock clock() {
            return new MutableClock();
        }
    }

    @MockitoBean
    private MemberService memberService;

    @Autowired
    private LiquidityBotRunService service;

    @Autowired
    private MutableClock clock;

    @MockitoSpyBean
    private LimitOrderService limitOrderService;

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("거래 개시 30분 전에는 실행하지 않는다")
    void notDueBefore30Minutes() {
        long leagueId = league(2, "AAAAAAA");
        clock.set(START.plusMinutes(29));

        assertThat(service.runIfDue(leagueId)).isFalse();

        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getUpdatedAt().equals(START)
                && quote.getReferencePrice() == 10_000);
    }

    @Test
    @DisplayName("최근 15분 체결량이 20주 이상이면 VWAP를 100원 반올림해 종목별 기준 가격으로 저장한다")
    void updatesWithVwap() {
        long leagueId = league(2, "BBBBBBB");
        List<Long> stocks = stockIds(leagueId);
        LocalDateTime at = START.plusMinutes(30);
        // 첫 종목: 15분 구간 경계 정각 포함 20주 -> (10x11,000 + 10x11,100)/20 = 11,050 -> 11,100
        // 구간 시작 1초 전 체결은 제외
        trade(leagueId, stocks.get(0), 1, 11_000, 10, at.minusMinutes(15));
        trade(leagueId, stocks.get(0), 1, 11_100, 10, at);
        trade(leagueId, stocks.get(0), 1, 50_000, 30, at.minusMinutes(15).minusSeconds(1));
        // 둘째 종목: 사용자·봇 체결 20주, VWAP 10,050 -> 10,100
        trade(leagueId, stocks.get(1), 1, 10_000, 10, at.minusMinutes(1));
        trade(leagueId, stocks.get(1), 1, 10_100, 10, at.minusMinutes(2));
        clock.set(at);

        assertThat(service.runIfDue(leagueId)).isTrue();

        assertThat(quote(leagueId, stocks.get(0)).getReferencePrice()).isEqualTo(11_100);
        assertThat(quote(leagueId, stocks.get(1)).getReferencePrice()).isEqualTo(10_100);
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getUpdatedAt().equals(at));
    }

    @Test
    @DisplayName("최근 15분 체결량이 20주 미만이면 직전 기준 가격을 유지하고 실행 시각만 기록한다")
    void keepsPreviousBelow20() {
        long leagueId = league(2, "CCCCCCC");
        LocalDateTime at = START.plusMinutes(30);
        trade(leagueId, stockIds(leagueId).get(0), 1, 12_000, 19, at.minusMinutes(1));
        clock.set(at);

        assertThat(service.runIfDue(leagueId)).isTrue();

        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getReferencePrice() == 10_000
                && quote.getUpdatedAt().equals(at));
    }

    @Test
    @DisplayName("거래일 전환 이후 첫 정기 실행은 09:30이고 직전 호가 산정 기준 가격을 유지한다")
    void afterDayChangeFirstRunAt0930() {
        long leagueId = league(2, "DDDDDDD");
        closeDayOne(leagueId, LocalDateTime.of(2026, 11, 16, 9, 0, 1));

        clock.set(LocalDateTime.of(2026, 11, 16, 9, 0));
        assertThat(service.runIfDue(leagueId)).isFalse();
        clock.set(LocalDateTime.of(2026, 11, 16, 9, 29, 59));
        assertThat(service.runIfDue(leagueId)).isFalse();
        // 리그 시작 시각 기준 회차(10:00 + 30분 × k)였던 09:00 정각 회차는 쓰지 않는다
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getUpdatedAt().equals(START));

        LocalDateTime at = LocalDateTime.of(2026, 11, 16, 9, 30);
        clock.set(at);
        assertThat(service.runIfDue(leagueId)).isTrue();
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getReferencePrice() == 10_000
                && quote.getUpdatedAt().equals(at));
    }

    @Test
    @DisplayName("거래일 전환 이후에는 그 거래일 시작 시각 기준 30분 간격으로 실행한다")
    void afterDayChangeEvery30Minutes() {
        long leagueId = league(1, "IIIIIII");
        closeDayOne(leagueId, LocalDateTime.of(2026, 11, 16, 9, 0, 1));
        clock.set(LocalDateTime.of(2026, 11, 16, 9, 30, 10));
        assertThat(service.runIfDue(leagueId)).isTrue();

        clock.set(LocalDateTime.of(2026, 11, 16, 9, 59, 59));
        assertThat(service.runIfDue(leagueId)).isFalse();
        clock.set(LocalDateTime.of(2026, 11, 16, 10, 0));
        assertThat(service.runIfDue(leagueId)).isTrue();
    }

    @Test
    @DisplayName("거래일 전환 이후 최근 15분 체결량이 20주 이상이면 VWAP를 쓰고 기준가로 되돌리지 않는다")
    void afterDayChangeUsesVwapNotBasePrice() {
        long leagueId = league(1, "JJJJJJJ");
        long stockId = stockIds(leagueId).getFirst();
        LocalDateTime at = LocalDateTime.of(2026, 11, 16, 9, 30);
        trade(leagueId, stockId, 2, 12_000, 20, at.minusMinutes(1));
        closeDayOne(leagueId, LocalDateTime.of(2026, 11, 16, 9, 0, 1));
        clock.set(at);

        assertThat(service.runIfDue(leagueId)).isTrue();

        assertThat(quote(leagueId, stockId).getReferencePrice()).isEqualTo(12_000);
    }

    @Test
    @DisplayName("00:00~09:00에 시작한 리그는 시작 당일 09:00 이후에도 시작 시각 기준 일정을 유지한다")
    void dawnStartedLeagueKeepsStartAnchor() {
        LocalDateTime dawn = LocalDateTime.of(2026, 11, 15, 3, 10);
        long leagueId = league(1, "KKKKKKK", dawn);

        clock.set(LocalDateTime.of(2026, 11, 15, 9, 39, 59));
        assertThat(service.runIfDue(leagueId)).isTrue();
        clock.set(LocalDateTime.of(2026, 11, 15, 9, 40));
        assertThat(service.runIfDue(leagueId)).isTrue();
        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getUpdatedAt()
                .equals(LocalDateTime.of(2026, 11, 15, 9, 40)));
    }

    @Test
    @DisplayName("거래일 전환 처리 전에는 실행하지 않고 다음 확인에서 다시 시도한다")
    void skipsWhileTradingDayChangePending() {
        long leagueId = league(2, "EEEEEEE");
        clock.set(LocalDateTime.of(2026, 11, 16, 9, 30, 5));

        assertThatThrownBy(() -> service.runIfDue(leagueId))
                .isInstanceOfSatisfying(NaspiBizException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(ErrorCode.TRADING_DAY_CHANGE_PENDING));

        assertThat(quotesOf(leagueId)).allMatch(quote -> quote.getUpdatedAt().equals(START));
    }

    @Test
    @DisplayName("같은 회차는 한 번만 실행한다")
    void runsOncePerSlot() {
        long leagueId = league(2, "FFFFFFF");
        clock.set(START.plusMinutes(30).plusSeconds(10));

        assertThat(service.runIfDue(leagueId)).isTrue();
        assertThat(service.runIfDue(leagueId)).isFalse();

        clock.set(START.plusMinutes(60));
        assertThat(service.runIfDue(leagueId)).isTrue();
    }

    @Test
    @DisplayName("체결 직후 즉시 보충하지 않고 다음 정기 실행에서 기존 잔량을 취소하고 목표 잔량으로 교체한다")
    void replenishesPartialFillAtNextRun() {
        long leagueId = league(1, "GGGGGGG");
        long stockId = stockIds(leagueId).getFirst();
        long user = 5_000L;
        entityManager.persist(Account.open(leagueId, user, 1_000_000));
        entityManager.persist(Holding.allocate(leagueId, user, stockId, 200));
        final long buyId = placeBot(leagueId, stockId, OrderSide.BUY, 9_900, 50);
        placeBot(leagueId, stockId, OrderSide.SELL, 10_100, 50);
        // 15주 체결 (20주 미만이라 기준 가격은 유지된다)
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.SELL, 9_900, 15));

        clock.set(START.plusMinutes(29));
        assertThat(service.runIfDue(leagueId)).isFalse();
        assertThat(botOpen(leagueId, OrderSide.BUY)).singleElement().satisfies(order -> {
            assertThat(order.orderId()).isEqualTo(buyId);
            assertThat(order.remainingQuantity()).isEqualTo(35);
        });

        clock.set(START.plusMinutes(30));
        assertThat(service.runIfDue(leagueId)).isTrue();
        entityManager.flush();
        entityManager.clear();

        Order old = entityManager.find(Order.class, buyId);
        assertThat(old.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(old.filledQuantity()).isEqualTo(15);
        assertThat(old.canceledQuantity()).isEqualTo(35);
        assertThat(botOpen(leagueId, OrderSide.BUY)).singleElement().satisfies(order -> {
            assertThat(order.orderId()).isNotEqualTo(buyId);
            assertThat(order.price()).isEqualTo(9_900);
            assertThat(order.remainingQuantity()).isEqualTo(50);
        });
        assertThat(botOpen(leagueId, OrderSide.SELL)).singleElement()
                .satisfies(order -> assertThat(order.remainingQuantity()).isEqualTo(50));
    }

    @Test
    @DisplayName("가격과 잔량이 목표와 같으면 다음 실행에서도 같은 주문을 유지한다")
    void keepsMatchingOrdersAcrossRuns() {
        long leagueId = league(1, "QQQQQQQ");
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = placeBot(leagueId, stockId, OrderSide.BUY, 9_900, 50);
        final long sellId = placeBot(leagueId, stockId, OrderSide.SELL, 10_100, 50);

        clock.set(START.plusMinutes(30));
        assertThat(service.runIfDue(leagueId)).isTrue();
        assertThat(service.runIfDue(leagueId)).isFalse();

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .extracting(OpenLimitOrder::orderId).containsExactly(buyId, sellId);
    }

    @Test
    @DisplayName("호가 산정 기준 가격이 바뀌면 양방향 기존 주문을 취소하고 새 가격으로 교체한다")
    void replacesOnPriceChange() {
        long leagueId = league(1, "RRRRRRR");
        long stockId = stockIds(leagueId).getFirst();
        final long buyId = placeBot(leagueId, stockId, OrderSide.BUY, 9_900, 50);
        final long sellId = placeBot(leagueId, stockId, OrderSide.SELL, 10_100, 50);
        LocalDateTime at = START.plusMinutes(30);
        trade(leagueId, stockId, 1, 10_500, 20, at.minusMinutes(1));
        clock.set(at);

        assertThat(service.runIfDue(leagueId)).isTrue();
        entityManager.flush();
        entityManager.clear();

        assertThat(entityManager.find(Order.class, buyId).getStatus())
                .isEqualTo(OrderStatus.CANCELED);
        assertThat(entityManager.find(Order.class, sellId).getStatus())
                .isEqualTo(OrderStatus.CANCELED);
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .extracting(OpenLimitOrder::side, OpenLimitOrder::price)
                .containsExactly(tuple(OrderSide.BUY, 10_400L), tuple(OrderSide.SELL, 10_600L));
    }

    @Test
    @DisplayName("사용자 대기 주문이 충분해도 보유 자산 범위에서 양방향을 공급한다")
    void suppliesRegardlessOfUserOrders() {
        long leagueId = league(1, "SSSSSSS");
        long stockId = stockIds(leagueId).getFirst();
        long user = 5_000L;
        entityManager.persist(Account.open(leagueId, user, 10_000_000));
        entityManager.persist(Holding.allocate(leagueId, user, stockId, 500));
        entityManager.flush();
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.BUY, 9_000, 200));
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.SELL, 11_000, 200));
        clock.set(START.plusMinutes(30));

        assertThat(service.runIfDue(leagueId)).isTrue();

        assertThat(botOpen(leagueId, OrderSide.BUY)).hasSize(1);
        assertThat(botOpen(leagueId, OrderSide.SELL)).hasSize(1);
    }

    @Test
    @DisplayName("종목별 매수·매도 대기 주문은 각각 최대 1건이다")
    void atMostOneOrderPerSide() {
        long leagueId = league(2, "TTTTTTT");
        List<Long> stocks = stockIds(leagueId);
        for (int run = 1; run <= 3; run++) {
            LocalDateTime at = START.plusMinutes(30L * run);
            // 회차마다 기준 가격이 바뀌어 매번 교체가 일어난다
            trade(leagueId, stocks.get(0), 1, 10_000 + 500L * run, 20, at.minusMinutes(1));
            clock.set(at);
            assertThat(service.runIfDue(leagueId)).isTrue();
            for (long stockId : stocks) {
                assertThat(botOpen(leagueId, OrderSide.BUY))
                        .filteredOn(order -> order.stockId() == stockId).hasSize(1);
                assertThat(botOpen(leagueId, OrderSide.SELL))
                        .filteredOn(order -> order.stockId() == stockId).hasSize(1);
            }
        }
    }

    @Test
    @DisplayName("취소나 접수 결과가 불명확하면 예외를 전파하고 후속 신규 주문을 제출하지 않는다")
    void propagatesWhenCancelFails() {
        long leagueId = league(1, "UUUUUUU");
        long stockId = stockIds(leagueId).getFirst();
        placeBot(leagueId, stockId, OrderSide.BUY, 9_800, 50);
        clearInvocations(limitOrderService);
        doThrow(new NaspiBizException(ErrorCode.ORDER_NOT_FOUND)).when(limitOrderService)
                .cancelOrder(anyLong(), anyLong(), anyLong());
        clock.set(START.plusMinutes(30));

        assertThatThrownBy(() -> service.runIfDue(leagueId))
                .isInstanceOf(NaspiBizException.class);

        verify(limitOrderService, never()).placeLimitOrder(any());
    }

    @Test
    @DisplayName("한 종목이 보류돼도 다른 종목은 정상 처리한다")
    void holdsOneStockOthersProceed() {
        long leagueId = league(2, "LLLLLLL");
        List<Long> stocks = stockIds(leagueId);
        deleteBotHolding(leagueId, stocks.get(0));
        clock.set(START.plusMinutes(30));

        assertThat(service.runIfDue(leagueId)).isTrue();

        List<OpenLimitOrder> open = orderQueryService.findOpenLimitOrders(leagueId, BOT);
        assertThat(open).filteredOn(order -> order.stockId() == stocks.get(0))
                .extracting(OpenLimitOrder::side).containsExactly(OrderSide.BUY);
        assertThat(open).filteredOn(order -> order.stockId() == stocks.get(1))
                .extracting(OpenLimitOrder::side)
                .containsExactly(OrderSide.BUY, OrderSide.SELL);
    }

    @Test
    @DisplayName("자산이 생기면 다음 정기 실행에서 재산정 후 주문을 재개한다")
    void resumesWhenAssetsArrive() {
        long leagueId = league(1, "MMMMMMM");
        long stockId = stockIds(leagueId).getFirst();
        deleteBotHolding(leagueId, stockId);
        clock.set(START.plusMinutes(30));
        service.runIfDue(leagueId);
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .extracting(OpenLimitOrder::side).containsExactly(OrderSide.BUY);
        final long buyId = botOpen(leagueId, OrderSide.BUY).getFirst().orderId();

        entityManager.persistAndFlush(Holding.allocate(leagueId, BOT, stockId, 40));
        clock.set(START.plusMinutes(60));
        service.runIfDue(leagueId);

        assertThat(botOpen(leagueId, OrderSide.BUY)).extracting(OpenLimitOrder::orderId)
                .containsExactly(buyId);
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .filteredOn(order -> order.side() == OrderSide.SELL)
                .singleElement().satisfies(order -> assertThat(order.remainingQuantity())
                        .isEqualTo(40));
    }

    @Test
    @DisplayName("자산이 소진돼도 추가 현금이나 주식을 지급하지 않는다")
    void noTopUpWhenExhausted() {
        long leagueId = league(2, "NNNNNNN");
        stockIds(leagueId).forEach(stockId -> deleteBotHolding(leagueId, stockId));
        setBotCash(leagueId, 0);
        clock.set(START.plusMinutes(30));

        assertThat(service.runIfDue(leagueId)).isTrue();
        entityManager.flush();
        entityManager.clear();

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT)).isEmpty();
        assertThat(entityManager.getEntityManager().createQuery(
                        "select a.deposit from Account a where a.leagueId = :l and a.playerId = :p",
                        Long.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult()).isZero();
        assertThat(entityManager.getEntityManager().createQuery(
                        "select count(h) from Holding h where h.leagueId = :l and h.playerId = :p",
                        Long.class)
                .setParameter("l", leagueId).setParameter("p", BOT).getSingleResult()).isZero();
    }

    @Test
    @DisplayName("사용자와 봇 사이 거래에는 거래일별 수량 상한이 없어 전량 체결된 방향은 다음 실행에서 다시 50주를 접수한다")
    void fullyFilledSideIsReplenished() {
        long leagueId = league(1, "OOOOOOO");
        long stockId = stockIds(leagueId).getFirst();
        long user = 5_000L;
        entityManager.persist(Account.open(leagueId, user, 1_000_000));
        entityManager.persist(Holding.allocate(leagueId, user, stockId, 200));
        entityManager.flush();

        clock.set(START.plusMinutes(30));
        service.runIfDue(leagueId);
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.SELL, 9_900, 50));
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .noneMatch(order -> order.side() == OrderSide.BUY);

        clock.set(START.plusMinutes(60));
        service.runIfDue(leagueId);
        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .filteredOn(order -> order.side() == OrderSide.BUY)
                .singleElement().satisfies(order -> assertThat(order.remainingQuantity())
                        .isEqualTo(50));
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, user, stockId,
                OrderSide.SELL, 9_900, 50));

        Long traded = entityManager.getEntityManager().createQuery(
                        "select sum(t.quantity) from Trade t where t.leagueId = :l", Long.class)
                .setParameter("l", leagueId).getSingleResult();
        assertThat(traded).isEqualTo(100);
    }

    @Test
    @DisplayName("상·하한가 보정 후 최종 매수 가격으로 수량을 계산해 접수한다")
    void usesClampedPriceForQuantity() {
        long leagueId = league(1, "PPPPPPP");
        long stockId = stockIds(leagueId).getFirst();
        setBotCash(leagueId, 722_222);
        LocalDateTime at = START.plusMinutes(30);
        // VWAP 20,000원 -> 매수 19,800원이 1일차 상한가 13,000원으로 보정된다
        trade(leagueId, stockId, 1, 20_000, 20, at.minusMinutes(1));
        clock.set(at);

        service.runIfDue(leagueId);

        assertThat(orderQueryService.findOpenLimitOrders(leagueId, BOT))
                .filteredOn(order -> order.side() == OrderSide.BUY)
                .singleElement().satisfies(order -> {
                    assertThat(order.price()).isEqualTo(13_000);
                    // 예산 649,999원 ÷ 13,000원 = 49주 (19,800원 기준이면 32주)
                    assertThat(order.remainingQuantity()).isEqualTo(49);
                });
    }

    @Test
    @DisplayName("봇과 bot_quote가 없는 리그는 실행하지 않는다")
    void skipsLeagueWithoutBot() {
        long leagueId = league(0, "HHHHHHH");
        clock.set(START.plusMinutes(30));

        assertThat(service.runIfDue(leagueId)).isFalse();
    }

    private long placeBot(long leagueId, long stockId, OrderSide side, long price,
            long quantity) {
        return limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, BOT, stockId,
                side, price, quantity)).orderId();
    }

    private List<OpenLimitOrder> botOpen(long leagueId, OrderSide side) {
        return orderQueryService.findOpenLimitOrders(leagueId, BOT).stream()
                .filter(order -> order.side() == side).toList();
    }

    private void deleteBotHolding(long leagueId, long stockId) {
        entityManager.flush();
        entityManager.getEntityManager().createQuery(
                        "delete from Holding h where h.leagueId = :l and h.playerId = :p"
                                + " and h.stockId = :s")
                .setParameter("l", leagueId).setParameter("p", BOT).setParameter("s", stockId)
                .executeUpdate();
        entityManager.clear();
    }

    private void setBotCash(long leagueId, long cash) {
        entityManager.flush();
        entityManager.getEntityManager().createQuery(
                        "update Account a set a.deposit = :c where a.leagueId = :l"
                                + " and a.playerId = :p")
                .setParameter("c", cash).setParameter("l", leagueId).setParameter("p", BOT)
                .executeUpdate();
        entityManager.clear();
    }

    private void closeDayOne(long leagueId, LocalDateTime at) {
        TradingDay day = entityManager.getEntityManager().createQuery(
                        "select d from TradingDay d where d.leagueId = :l and d.dayNumber = 1",
                        TradingDay.class)
                .setParameter("l", leagueId).getSingleResult();
        day.close(at);
        entityManager.flush();
    }

    private void trade(long leagueId, long stockId, int tradingDay, long price, long quantity,
            LocalDateTime executedAt) {
        Order sell = order(leagueId, 10, stockId, OrderSide.SELL, price, quantity, tradingDay);
        Order buy = order(leagueId, 20, stockId, OrderSide.BUY, price, quantity, tradingDay);
        entityManager.persist(Trade.record(new Execution(sell, buy, price, quantity), tradingDay,
                executedAt));
        entityManager.flush();
    }

    private Order order(long leagueId, long playerId, long stockId, OrderSide side, long price,
            long quantity, int tradingDay) {
        Order order = Order.limit(leagueId, playerId, stockId, side, price, quantity, tradingDay,
                START);
        ReflectionTestUtils.setField(order, "id", 1L);
        return order;
    }

    private List<BotQuote> quotesOf(long leagueId) {
        entityManager.flush();
        entityManager.clear();
        return entityManager.getEntityManager()
                .createQuery("select q from BotQuote q where q.leagueId = :l", BotQuote.class)
                .setParameter("l", leagueId).getResultList();
    }

    private BotQuote quote(long leagueId, long stockId) {
        return quotesOf(leagueId).stream().filter(q -> q.getStockId() == stockId).findFirst()
                .orElseThrow();
    }

    private List<Long> stockIds(long leagueId) {
        return entityManager.getEntityManager()
                .createQuery("select s.id from Stock s where s.leagueId = :l order by s.id",
                        Long.class)
                .setParameter("l", leagueId).getResultList();
    }

    /** 시작된 리그에 종목 stockCount개를 상장·개시하고 종목별 시세(1일차 10,000원, 2일차 11,000원)와 bot_quote를 만든다. */
    private long league(int stockCount, String inviteCode) {
        return league(stockCount, inviteCode, START);
    }

    private long league(int stockCount, String inviteCode, LocalDateTime start) {
        clock.set(start);
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of(inviteCode), start.minusDays(1)));
        List<Player> players = LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                .mapToObj(memberId -> {
                    Player player = Player.enter(league.getId(), memberId, start.minusDays(1));
                    player.completeListing(start.minusDays(1));
                    return player;
                })
                .toList();
        league.start(players, start);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
        entityManager.persistAndFlush(league);

        long leagueId = league.getId();
        for (int i = 1; i <= stockCount; i++) {
            Stock stock = Stock.list(leagueId, BOT * 100 + i, StockName.of("종목" + i),
                    StockDescription.of("소개"), i);
            stock.open();
            long stockId = entityManager.persistAndGetId(stock, Long.class);
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 2, 11_000));
            entityManager.persist(BotQuote.open(leagueId, stockId, BOT, 10_000, start));
        }
        entityManager.persist(Account.open(leagueId, BOT, 75_000_000));
        stockIds(leagueId).forEach(stockId ->
                entityManager.persist(Holding.allocate(leagueId, BOT, stockId, 250)));
        entityManager.flush();
        return leagueId;
    }
}
