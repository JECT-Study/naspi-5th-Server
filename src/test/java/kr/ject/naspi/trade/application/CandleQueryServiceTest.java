package kr.ject.naspi.trade.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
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
import kr.ject.naspi.market.application.NewsPriceService;
import kr.ject.naspi.market.application.PublishedNews;
import kr.ject.naspi.market.application.StockExecutionService;
import kr.ject.naspi.market.application.StockPriceHistoryService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.trade.domain.TradeOrder;
import kr.ject.naspi.trade.domain.TradeSide;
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

@ActiveProfiles("test")
@DataJpaTest
@Import({CandleQueryService.class, TradeExecutionService.class, AssetTradeService.class,
        LeagueTradingService.class, LeagueQueryService.class, StockQueryService.class,
        StockExecutionService.class, StockTradingDayService.class, NewsPriceService.class,
        StockPriceHistoryService.class, LocalStockSnapshotCache.class,
        CandleQueryServiceTest.Config.class})
class CandleQueryServiceTest {

    /** 봉 경계가 아닌 리그 시작 일시. */
    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 15, 14, 37, 25);
    private static final LocalDateTime DAY_2 = LocalDateTime.of(2026, 11, 16, 9, 0);
    private static final LocalDateTime DAY_3 = LocalDateTime.of(2026, 11, 17, 9, 0);
    private static final long LISTER_MEMBER = 1L;
    private static final long SELLER_MEMBER = 2L;
    private static final long BUYER_MEMBER = 3L;
    private static final long OUTSIDER_MEMBER = 99L;

    @TestConfiguration
    static class Config {

        @Bean
        SettableClock clock() {
            return new SettableClock();
        }
    }

    /** 테스트가 현재 시각을 옮길 수 있는 시계. */
    static class SettableClock extends Clock {

        private LocalDateTime now = STARTED_AT;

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
    private CandleQueryService queryService;

    @Autowired
    private TradeExecutionService tradeExecutionService;

    @Autowired
    private NewsPriceService newsPriceService;

    @Autowired
    private StockTradingDayService stockTradingDayService;

    @Autowired
    private SettableClock clock;

    @Autowired
    private TestEntityManager entityManager;

    private League league;
    private long leagueId;
    private long stockId;
    private long otherStockId;
    private long buyerPlayer;
    private int sequence;

    @BeforeEach
    void setUp() {
        setClock(STARTED_AT);
        league = startedLeague();
        leagueId = league.getId();
        List<Long> players = playerIds(leagueId);
        final long listerPlayer = players.get(0);
        final long sellerPlayer = players.get(1);
        buyerPlayer = players.get(2);
        stockId = openStock(listerPlayer, "종목");
        otherStockId = openStock(sellerPlayer, "다른 종목");
        for (long player : players) {
            entityManager.persist(Account.open(leagueId, player, 1_000_000));
            entityManager.persist(Holding.allocate(leagueId, player, stockId,
                    player == listerPlayer ? 3_000 : player == sellerPlayer ? 100 : 0));
            entityManager.persist(Holding.allocate(leagueId, player, otherStockId,
                    player == sellerPlayer ? 3_000 : 0));
        }
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("1일봉은 거래일 하루의 현재가 변동과 체결 수량을 집계하고, 종가는 그 거래일의 확정 종가와 같다")
    void dailyCandleAggregatesTradingDay() {
        news(stockId, STARTED_AT.plusMinutes(5), 1, false);
        trade(stockId, STARTED_AT.plusMinutes(6), 3);
        news(stockId, STARTED_AT.plusHours(2), 1, true);
        trade(stockId, STARTED_AT.plusHours(3), 1);
        // 09:00 이후 전환 전에 발행된 뉴스는 새 거래일의 변동이라 1일차 종가에 들어가지 않는다
        news(stockId, DAY_2.plusSeconds(1), 2, true);
        closeTradingDay(DAY_2.plusSeconds(2), 1);
        setClock(DAY_2.plusHours(1));

        List<CandleView> candles = queryService.getCandles(BUYER_MEMBER, leagueId, stockId,
                CandleInterval.DAY_1);

        final long confirmedClose = entityManager.getEntityManager().createQuery(
                        "select p.closePrice from StockDailyPrice p "
                                + "where p.stockId = :s and p.tradingDay = 1", Long.class)
                .setParameter("s", stockId).getSingleResult();
        assertThat(candles).containsExactly(
                new CandleView(STARTED_AT, 100_000, 100_000, 88_000, 98_500, 4),
                new CandleView(DAY_2, 98_500, 110_300, 98_500, 110_300, 0));
        assertThat(candles.getFirst().closePrice()).isEqualTo(confirmedClose);
    }

    @Test
    @DisplayName("현재가 변동이 없는 거래일의 1일봉은 직전 봉 종가를 유지하고, 체결이 없으면 거래량이 0이다")
    void dailyCandleWithoutChangesKeepsPreviousClose() {
        news(stockId, STARTED_AT.plusMinutes(5), 1, true);
        closeTradingDay(DAY_2, 1);
        closeTradingDay(DAY_3, 2);
        setClock(DAY_3.plusHours(1));

        List<CandleView> candles = queryService.getCandles(BUYER_MEMBER, leagueId, stockId,
                CandleInterval.DAY_1);

        assertThat(candles.get(1)).isEqualTo(
                new CandleView(DAY_2, 112_000, 112_000, 112_000, 112_000, 0));
    }

    @Test
    @DisplayName("10분봉은 리그 시작 일시가 속한 봉의 경계부터 현재 진행 중인 봉까지 오래된 순으로 집계한다")
    void minuteCandlesFromLeagueStart() {
        news(stockId, STARTED_AT.plusMinutes(5), 1, true);
        trade(stockId, STARTED_AT.plusMinutes(6), 3);
        setClock(LocalDateTime.of(2026, 11, 15, 15, 0, 1));

        List<CandleView> candles = queryService.getCandles(SELLER_MEMBER, leagueId, stockId,
                CandleInterval.MINUTE_10);

        assertThat(candles).containsExactly(
                new CandleView(LocalDateTime.of(2026, 11, 15, 14, 30), 100_000, 100_000, 100_000,
                        100_000, 0),
                new CandleView(LocalDateTime.of(2026, 11, 15, 14, 40), 100_000, 112_000, 100_000,
                        112_000, 3),
                new CandleView(LocalDateTime.of(2026, 11, 15, 14, 50), 112_000, 112_000, 112_000,
                        112_000, 0),
                new CandleView(LocalDateTime.of(2026, 11, 15, 15, 0), 112_000, 112_000, 112_000,
                        112_000, 0));
        assertThat(queryService.getCandles(SELLER_MEMBER, leagueId, stockId,
                CandleInterval.HOUR_1)).extracting(CandleView::startedAt).containsExactly(
                        LocalDateTime.of(2026, 11, 15, 14, 0),
                        LocalDateTime.of(2026, 11, 15, 15, 0));
    }

    @Test
    @DisplayName("다른 종목의 현재가 변동과 체결은 캔들에 섞이지 않는다")
    void onlyThisStock() {
        news(otherStockId, STARTED_AT.plusMinutes(5), 1, true);
        trade(otherStockId, STARTED_AT.plusMinutes(5), 5);
        trade(stockId, STARTED_AT.plusMinutes(6), 1);

        assertThat(queryService.getCandles(BUYER_MEMBER, leagueId, stockId,
                CandleInterval.DAY_1)).containsExactly(
                        new CandleView(STARTED_AT, 100_000, 100_000, 100_000, 100_000, 1));
        assertThat(queryService.getCandles(BUYER_MEMBER, leagueId, otherStockId,
                CandleInterval.DAY_1)).containsExactly(
                        new CandleView(STARTED_AT, 100_000, 112_000, 100_000, 112_000, 5));
    }

    @Test
    @DisplayName("시작 전 리그는 거래일이 없으므로 빈 배열이다")
    void waitingLeagueReturnsEmpty() {
        League waiting = entityManager.persistAndFlush(League.create(
                LeagueName.of("대기실"), InviteCode.of("BBBBBBB"), STARTED_AT.minusHours(1)));
        Player player = Player.enter(waiting.getId(), SELLER_MEMBER, STARTED_AT.minusHours(1));
        player.completeListing(STARTED_AT.minusHours(1));
        long playerId = entityManager.persistAndGetId(player, Long.class);
        long waitingStock = entityManager.persistAndGetId(Stock.list(waiting.getId(), playerId,
                StockName.of("대기 종목"), StockDescription.of("소개"), 10), Long.class);
        entityManager.flush();
        entityManager.clear();

        assertThat(queryService.getCandles(SELLER_MEMBER, waiting.getId(), waitingStock,
                CandleInterval.MINUTE_10)).isEmpty();
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 캔들을 조회할 수 없다")
    void outsiderForbidden() {
        assertThatThrownBy(() -> queryService.getCandles(OUTSIDER_MEMBER, leagueId, stockId,
                CandleInterval.DAY_1))
                .isInstanceOfSatisfying(NaspiBizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    @DisplayName("종료 상태인 리그는 캔들을 조회할 수 없다")
    void endedLeagueRejected() {
        setClock(league.getEndsAt());
        endLeague();

        assertThatThrownBy(() -> queryService.getCandles(SELLER_MEMBER, leagueId, stockId,
                CandleInterval.DAY_1))
                .isInstanceOfSatisfying(NaspiBizException.class,
                        e -> assertThat(e.getErrorCode())
                                .isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED));
    }

    @Test
    @DisplayName("접근 확인 없이 조회하는 진입점은 종료 시각 이후에도 종료 시각까지의 봉만 만든다")
    void withoutMemberCheckStopsAtEndsAt() {
        setClock(league.getEndsAt().plusHours(3));

        List<CandleView> days = queryService.getCandles(leagueId, stockId, CandleInterval.DAY_1);
        List<CandleView> hours = queryService.getCandles(leagueId, stockId,
                CandleInterval.HOUR_1);

        assertThat(days).hasSize(7);
        assertThat(hours.getLast().startedAt()).isEqualTo(league.getEndsAt().minusHours(1));
    }

    @Test
    @DisplayName("리그에 없는 종목은 조회할 수 없다")
    void unknownStock() {
        assertThatThrownBy(() -> queryService.getCandles(SELLER_MEMBER, leagueId,
                stockId + 1000, CandleInterval.DAY_1))
                .isInstanceOfSatisfying(NaspiBizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STOCK_NOT_FOUND));
    }

    /** 구매자가 현재가로 매수한다. */
    private void trade(long targetStockId, LocalDateTime at, long quantity) {
        setClock(at);
        tradeExecutionService.execute(new TradeOrder(leagueId, buyerPlayer, targetStockId,
                TradeSide.BUY, quantity, "r" + ++sequence));
        entityManager.flush();
        entityManager.clear();
    }

    /** 강도 99의 뉴스를 발행해 현재가를 바꾼다. */
    private void news(long targetStockId, LocalDateTime at, int tradingDay, boolean positive) {
        newsPriceService.applyNews(new PublishedNews(leagueId, targetStockId, ++sequence,
                positive, 99, tradingDay, at));
        entityManager.flush();
        entityManager.clear();
    }

    /** 거래일을 마감해 종가를 확정하고 다음 거래일 시세를 만든다. */
    private void closeTradingDay(LocalDateTime at, int closingDay) {
        setClock(at);
        stockTradingDayService.changeTradingDay(leagueId, closingDay);
        entityManager.flush();
        entityManager.clear();
    }

    /** 같은 리그 종목끼리 색이 겹치지 않도록 1~10을 차례로 쓴다. */
    private int colorSeq;

    private int nextColor() {
        return colorSeq++ % 10 + 1;
    }

    private long openStock(long listerPlayer, String name) {
        Stock stock = Stock.list(leagueId, listerPlayer, StockName.of(name),
                StockDescription.of("소개"), nextColor());
        stock.open();
        long id = entityManager.persistAndGetId(stock, Long.class);
        entityManager.persist(StockDailyPrice.open(leagueId, id, 1,
                Stock.OPENING_PRICE));
        return id;
    }

    private List<Long> playerIds(long targetLeagueId) {
        return entityManager.getEntityManager().createQuery(
                        "select p.id from Player p where p.leagueId = :l order by p.id", Long.class)
                .setParameter("l", targetLeagueId).getResultList();
    }

    private void setClock(LocalDateTime at) {
        clock.now = at;
    }

    private League startedLeague() {
        League created = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그"), InviteCode.of("AAAAAAA"), STARTED_AT.minusDays(1)));
        List<Player> players = List.of(LISTER_MEMBER, SELLER_MEMBER, BUYER_MEMBER).stream()
                .map(memberId -> {
                    Player player = Player.enter(created.getId(), memberId,
                            STARTED_AT.minusDays(1));
                    player.completeListing(STARTED_AT.minusDays(1));
                    return entityManager.persist(player);
                })
                .toList();
        created.start(players, STARTED_AT);
        TradingDay.of(created.getId(), created.tradingSchedule()).forEach(entityManager::persist);
        return entityManager.persistAndFlush(created);
    }

    private void endLeague() {
        League ended = entityManager.find(League.class, leagueId);
        ended.end(ended.getEndsAt());
        entityManager.flush();
    }
}
