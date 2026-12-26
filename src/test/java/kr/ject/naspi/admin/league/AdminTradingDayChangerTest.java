package kr.ject.naspi.admin.league;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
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
import kr.ject.naspi.bot.application.LiquidityBotTradingDayOrderService;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.league.application.DailyAssetSnapshotUseCase;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.TradingDayChangeUseCase;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.league.domain.TradingSchedule;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.order.application.LimitOrderService;
import kr.ject.naspi.order.application.LimitOrderTestConfig;
import kr.ject.naspi.order.application.PlaceLimitOrder;
import kr.ject.naspi.order.domain.Order;
import kr.ject.naspi.order.domain.OrderSide;
import kr.ject.naspi.order.domain.OrderStatus;
import kr.ject.naspi.order.domain.Trade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 시각을 고정한 채 거래일만 강제로 넘겨, 실제 09:00 전환과 같은 처리가 되는지 실제 빈으로 검증한다. */
@ActiveProfiles("test")
@DataJpaTest
@Import({AdminTradingDayChanger.class, TradingDayChangeUseCase.class,
        StockTradingDayService.class, DailyAssetSnapshotUseCase.class, AssetQueryService.class,
        LimitOrderTestConfig.class, LiquidityBotTradingDayOrderService.class,
        LiquidityBotOrderService.class})
class AdminTradingDayChangerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 15, 0);
    private static final long BOT = 99_000L;
    private static final long BUYER = 5_000L;
    private static final long SELLER = 5_001L;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private Clock clock;

    @Autowired
    private AdminTradingDayChanger changer;

    @Autowired
    private LeagueQueryService leagueQueryService;

    @Autowired
    private LimitOrderService limitOrderService;

    @Autowired
    private TestEntityManager entityManager;

    @BeforeEach
    void setUp() {
        setNow(NOW);
        given(memberService.getNames(any())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(), id -> "회원" + id));
        });
    }

    @Test
    @DisplayName("강제 전환하면 현재 거래일이 1일 늘고 종가 확정·기준가 적용·미체결 만료·봇 주문이 실제 전환처럼 처리된다")
    void changesToNextDay() {
        long leagueId = league(NOW.minusHours(5));
        final long stockId = stockId(leagueId);
        place(leagueId, stockId, SELLER, OrderSide.SELL, 11_000, 3);
        place(leagueId, stockId, BUYER, OrderSide.BUY, 11_000, 3);
        final long openOrderId = place(leagueId, stockId, BUYER, OrderSide.BUY, 9_000, 1);

        assertThat(changer.changeToNextDay(leagueId, 1)).isEqualTo(TradingDayChangeResult.CHANGED);
        flushAndClear();

        assertThat(currentDay(leagueId)).isEqualTo(2);
        assertThat(days(leagueId)).filteredOn(TradingDay::isClosed)
                .extracting(TradingDay::getDayNumber).containsExactly(1);
        assertThat(list(StockDailyPrice.class, leagueId))
                .extracting(StockDailyPrice::getTradingDay, StockDailyPrice::getBasePrice,
                        StockDailyPrice::getClosePrice)
                .containsExactlyInAnyOrder(tuple(1, 10_000L, 11_000L), tuple(2, 11_000L, null));
        assertThat(entityManager.find(Order.class, openOrderId).getStatus())
                .isEqualTo(OrderStatus.EXPIRED);
        assertThat(list(Order.class, leagueId)).filteredOn(order -> order.getPlayerId() == BOT)
                .hasSize(2)
                .allMatch(order -> order.getTradingDay() == 2 && order.getStatus().isOpen());
    }

    @Test
    @DisplayName("강제 전환하면 리그 일정과 주문·체결 시각이 함께 앞당겨져 체결이 원래 거래일 구간에 남는다")
    void shiftsScheduleAndTrades() {
        long leagueId = league(NOW.minusHours(5));
        long stockId = stockId(leagueId);
        place(leagueId, stockId, SELLER, OrderSide.SELL, 11_000, 3);
        place(leagueId, stockId, BUYER, OrderSide.BUY, 11_000, 3);

        changer.changeToNextDay(leagueId, 1);
        flushAndClear();

        League league = entityManager.find(League.class, leagueId);
        assertThat(league.getStartedAt()).isEqualTo(NOW.minusHours(5).minusDays(1));
        assertThat(league.getEndsAt()).isEqualTo(league.tradingSchedule().endsAt());
        assertThat(days(leagueId))
                .extracting(TradingDay::getDayNumber, TradingDay::getStartsAt,
                        TradingDay::getEndsAt)
                .containsExactlyElementsOf(league.tradingSchedule().periods().stream()
                        .map(p -> tuple(p.dayNumber(), p.startsAt(), p.endsAt())).toList());
        TradingDay first = days(leagueId).getFirst();
        assertThat(list(Trade.class, leagueId)).hasSize(1).allSatisfy(trade -> {
            assertThat(trade.getTradingDay()).isEqualTo(1);
            assertThat(trade.getExecutedAt()).isEqualTo(NOW.minusDays(1))
                    .isBefore(first.getEndsAt());
        });
    }

    @Test
    @DisplayName("00:00~09:00에 시작해 1일차가 24시간보다 긴 리그도 한 번에 2일차로 전환된다")
    void changesLongFirstDay() {
        // 00:30에 시작한 1일차는 다음 날 09:00까지라 01:00에는 32시간이 남아 2일을 앞당겨야 한다
        LocalDateTime startedAt = NOW.toLocalDate().atTime(0, 30);
        setNow(startedAt.plusMinutes(30));
        long leagueId = league(startedAt);

        assertThat(changer.changeToNextDay(leagueId, 1)).isEqualTo(TradingDayChangeResult.CHANGED);
        assertThat(currentDay(leagueId)).isEqualTo(2);
    }

    @Test
    @DisplayName("화면에 보이던 거래일과 실제 거래일이 다르면 전환하지 않아 두 번 눌러도 한 번만 넘어간다")
    void ignoresDuplicateClick() {
        long leagueId = league(NOW.minusHours(5));

        changer.changeToNextDay(leagueId, 1);

        assertThat(changer.changeToNextDay(leagueId, 1))
                .isEqualTo(TradingDayChangeResult.DAY_MISMATCH);
        assertThat(currentDay(leagueId)).isEqualTo(2);
    }

    @Test
    @DisplayName("7일차까지 이어서 전환할 수 있고 7일차를 끝내면 리그 종료 처리 대상이 된다")
    void endsLeagueAfterLastDay() {
        long leagueId = league(NOW.minusHours(5));
        for (int day = 1; day < TradingSchedule.TRADING_DAYS; day++) {
            assertThat(changer.changeToNextDay(leagueId, day))
                    .isEqualTo(TradingDayChangeResult.CHANGED);
            assertThat(currentDay(leagueId)).isEqualTo(day + 1);
        }

        assertThat(changer.changeToNextDay(leagueId, TradingSchedule.TRADING_DAYS))
                .isEqualTo(TradingDayChangeResult.ENDING);
        assertThat(changer.changeToNextDay(leagueId, TradingSchedule.TRADING_DAYS))
                .isEqualTo(TradingDayChangeResult.ALREADY_ENDING);
        flushAndClear();

        assertThat(entityManager.find(League.class, leagueId).isEndDue(NOW)).isTrue();
        assertThat(days(leagueId)).filteredOn(TradingDay::isClosed).hasSize(6);
    }

    @Test
    @DisplayName("시작하지 않은 리그는 전환하지 않는다")
    void ignoresWaitingLeague() {
        League league = entityManager.persistAndFlush(
                League.create(LeagueName.of("리그"), InviteCode.of("BBBBBBB"), NOW));

        assertThat(changer.changeToNextDay(league.getId(), 1))
                .isEqualTo(TradingDayChangeResult.NOT_STARTED);
    }

    @Test
    @DisplayName("다른 리그의 일정은 바뀌지 않는다")
    void keepsOtherLeague() {
        long leagueId = league(NOW.minusHours(5));
        League other = startedLeague("CCCCCCC", NOW.minusHours(5));

        changer.changeToNextDay(leagueId, 1);
        flushAndClear();

        assertThat(entityManager.find(League.class, other.getId()).getStartedAt())
                .isEqualTo(NOW.minusHours(5));
        assertThat(days(other.getId())).noneMatch(TradingDay::isClosed);
    }

    private void setNow(LocalDateTime now) {
        given(clock.getZone()).willReturn(ClockConfig.KST);
        given(clock.instant()).willReturn(now.atZone(ClockConfig.KST).toInstant());
    }

    private int currentDay(long leagueId) {
        return leagueQueryService.findCurrentTradingDay(leagueId).orElseThrow().dayNumber();
    }

    private long place(long leagueId, long stockId, long playerId, OrderSide side, long price,
            long quantity) {
        return limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, playerId, stockId,
                side, price, quantity)).orderId();
    }

    private List<TradingDay> days(long leagueId) {
        return list(TradingDay.class, leagueId);
    }

    private <T> List<T> list(Class<T> type, long leagueId) {
        return entityManager.getEntityManager().createQuery("select e from "
                        + type.getSimpleName() + " e where e.leagueId = :l order by e.id", type)
                .setParameter("l", leagueId).getResultList();
    }

    private long stockId(long leagueId) {
        return list(Stock.class, leagueId).getFirst().getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    /** 시작한 리그에 종목 1개(1일차 기준가 10,000원)와 봇·매수자·매도자 자산을 만든다. */
    private long league(LocalDateTime startedAt) {
        long leagueId = startedLeague("AAAAAAA", startedAt).getId();
        Stock stock = Stock.list(leagueId, 10_000L, StockName.of("종목"),
                StockDescription.of("소개"), 1);
        stock.open();
        long stockId = entityManager.persistAndGetId(stock, Long.class);
        entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, 10_000));
        entityManager.persist(BotQuote.open(leagueId, stockId, BOT, 10_000, startedAt));
        for (long playerId : List.of(BOT, BUYER, SELLER)) {
            entityManager.persist(Account.open(leagueId, playerId, 100_000_000));
            entityManager.persist(Holding.allocate(leagueId, playerId, stockId, 250));
        }
        entityManager.flush();
        return leagueId;
    }

    private League startedLeague(String inviteCode, LocalDateTime startedAt) {
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of(inviteCode), startedAt.minusDays(1)));
        List<Player> players = LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                .mapToObj(memberId -> {
                    Player player = Player.enter(league.getId(), memberId, startedAt.minusDays(1));
                    player.completeListing(startedAt.minusDays(1));
                    return entityManager.persist(player);
                })
                .toList();
        players.forEach(player -> entityManager.persist(
                Account.open(league.getId(), player.getId(), 100_000_000)));
        league.start(players, startedAt);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
        return entityManager.persistAndFlush(league);
    }
}
