package kr.ject.naspi.trade.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.application.AssetTradeService;
import kr.ject.naspi.asset.application.AssetWithdrawalService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.DailyAssetSnapshotUseCase;
import kr.ject.naspi.league.application.LeagueEndAggregationUseCase;
import kr.ject.naspi.league.application.LeagueEndUseCase;
import kr.ject.naspi.league.application.LeagueLeaveUseCase;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.LeagueResultUseCase;
import kr.ject.naspi.league.application.LeagueServiceTestConfig;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.league.application.TradingDayChangeUseCase;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.LeagueResultPlayer;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.market.application.FinalEvaluationPriceService;
import kr.ject.naspi.market.application.StockExecutionService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.member.application.MemberWithdrawalUseCase;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeSide;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 체결이 회원 탈퇴·거래일 전환·리그 종료와 동시에 일어나도 리그 락으로 직렬화되는지 검증한다. 각자 트랜잭션을 커밋해야
 * 하므로 테스트 트랜잭션을 쓰지 않는다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({TradeService.class, TradeExecutionService.class, AssetTradeService.class,
        AssetQueryService.class, AssetWithdrawalService.class, MemberWithdrawalUseCase.class,
        LeagueServiceTestConfig.class, LeagueTradingService.class,
        LeagueQueryService.class,
        LeagueEndUseCase.class, LeagueEndAggregationUseCase.class, LeagueResultUseCase.class,
        TradingDayChangeUseCase.class, DailyAssetSnapshotUseCase.class,
        FinalEvaluationPriceService.class, StockTradingDayService.class,
        StockExecutionService.class, StockQueryService.class, LocalStockSnapshotCache.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TradeConcurrencyTest {

    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final LocalDateTime DAY2 = LocalDateTime.of(2026, 11, 16, 9, 0);
    private static final long CASH = 5_200_000;
    private static final long QUANTITY = 100;
    private static final long PRICE = Stock.OPENING_PRICE;
    private static final long MEMBER = 1L;
    private static final int TRADES = 6;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private LeagueLeaveUseCase leagueLeaveUseCase;

    @MockitoBean
    private Clock clock;

    @Autowired
    private TradeService tradeService;

    @Autowired
    private MemberWithdrawalUseCase memberWithdrawalUseCase;

    @Autowired
    private TradingDayChangeUseCase tradingDayChangeUseCase;

    @Autowired
    private LeagueEndUseCase leagueEndUseCase;

    @Autowired
    private LeagueEndAggregationUseCase aggregationUseCase;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private long leagueId;
    private long playerId;
    private long stockId;

    @BeforeEach
    void setUp() {
        given(memberService.getNames(any())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(), id -> "회원" + id));
        });
        setNow(STARTED_AT.plusHours(1));
        tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            League league = League.create(LeagueName.of("리그"), InviteCode.of("TRADEBB"),
                    STARTED_AT.minusDays(1));
            entityManager.persist(league);
            entityManager.flush();
            leagueId = league.getId();
            List<Player> players = new ArrayList<>();
            for (long memberId = MEMBER; memberId <= 3; memberId++) {
                Player player = Player.enter(leagueId, memberId, STARTED_AT.minusDays(1));
                player.completeListing(STARTED_AT.minusDays(1));
                entityManager.persist(player);
                players.add(player);
            }
            league.start(players, STARTED_AT);
            TradingDay.of(leagueId, league.tradingSchedule()).forEach(entityManager::persist);
            playerId = players.get(0).getId();
            Stock stock = Stock.list(leagueId, playerId, StockName.of("종목"),
                    StockDescription.of("소개"), 1);
            stock.open();
            entityManager.persist(stock);
            entityManager.flush();
            stockId = stock.getId();
            entityManager.persist(StockDailyPrice.open(leagueId, stockId, 1, PRICE));
            players.forEach(player -> {
                entityManager.persist(Account.open(leagueId, player.getId(), CASH));
                entityManager.persist(
                        Holding.allocate(leagueId, player.getId(), stockId, QUANTITY));
            });
        });
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> List.of("Trade", "DailyAssetSnapshot",
                "LeagueResultHolding", "LeagueResultPlayer", "LeagueResultStock", "LeagueResult",
                "Holding", "Account", "StockDailyPrice", "Stock", "TradingDay", "Player",
                "League").forEach(entity ->
                entityManager.createQuery("delete from " + entity).executeUpdate()));
    }

    @Test
    @DisplayName("탈퇴와 매매가 동시에 일어나도 탈퇴한 뒤에는 체결되지 않고 현금과 보유 주식은 모두 0이다")
    void withWithdrawal() throws Exception {
        List<Callable<ErrorCode>> tasks = trades(TradeSide.SELL);
        tasks.addAll(trades(TradeSide.BUY));
        tasks.add(3, () -> {
            memberWithdrawalUseCase.withdraw(MEMBER);
            return null;
        });

        assertThat(callTogether(tasks)).isSubsetOf(null, ErrorCode.WITHDRAWN_PLAYER);

        assertThat(account().getDeposit()).isZero();
        assertThat(account().isWithdrawn()).isTrue();
        assertThat(quantity()).isZero();
    }

    @Test
    @DisplayName("09:00 거래일 전환과 동시에 들어온 주문은 거절되지 않고 새 거래일의 주문으로 한 번씩 체결된다")
    void withTradingDayChange() throws Exception {
        setNow(DAY2);
        List<Callable<ErrorCode>> tasks = trades(TradeSide.BUY);
        tasks.add(3, () -> {
            tradingDayChangeUseCase.change(leagueId, DAY2);
            return null;
        });

        assertThat(callTogether(tasks)).containsOnlyNulls();

        assertThat(executed()).hasSize(TRADES)
                .allSatisfy(trade -> assertThat(trade.getTradingDay()).isEqualTo(2));
        assertThat(account().getDeposit()).isEqualTo(CASH - PRICE * TRADES);
        List<StockDailyPrice> prices = tx.execute(status -> entityManager.createQuery(
                "select d from StockDailyPrice d order by d.tradingDay", StockDailyPrice.class)
                .getResultList());
        assertThat(prices).extracting(StockDailyPrice::getVolume)
                .containsExactly(0L, (long) TRADES);
    }

    @Test
    @DisplayName("리그 종료와 동시에 들어온 주문은 종료 전에 체결되거나 거절되고, 최종 결과에는 체결된 주문이 모두 반영된다")
    void withLeagueEnd() throws Exception {
        LocalDateTime endsAt = tx.execute(status ->
                entityManager.find(League.class, leagueId).getEndsAt());
        tradingDayChangeUseCase.change(leagueId, endsAt.minusDays(1));
        setNow(endsAt.minusSeconds(1));
        List<Callable<ErrorCode>> tasks = trades(TradeSide.BUY);
        tasks.add(3, () -> {
            leagueEndUseCase.end(leagueId, endsAt);
            aggregationUseCase.aggregate(leagueId, endsAt);
            return null;
        });

        assertThat(callTogether(tasks)).isSubsetOf(null, ErrorCode.LEAGUE_ALREADY_ENDED);

        long expected = CASH - PRICE * executed().size();
        assertThat(account().getDeposit()).isEqualTo(expected);
        LeagueResultPlayer result = tx.execute(status -> entityManager.createQuery(
                        "select r from LeagueResultPlayer r where r.playerId = :p",
                        LeagueResultPlayer.class)
                .setParameter("p", playerId).getSingleResult());
        assertThat(result.getFinalCash()).isEqualTo(expected);
    }

    private void setNow(LocalDateTime now) {
        given(clock.getZone()).willReturn(ClockConfig.KST);
        given(clock.instant()).willReturn(now.atZone(ClockConfig.KST).toInstant());
    }

    /** 1주씩 주문하는 작업. 체결되면 {@code null}, 거절되면 오류 코드를 돌려준다. */
    private List<Callable<ErrorCode>> trades(TradeSide side) {
        List<Callable<ErrorCode>> tasks = new ArrayList<>();
        for (int i = 0; i < TRADES; i++) {
            String requestId = side + "-" + i;
            tasks.add(() -> {
                try {
                    tradeService.trade(MEMBER, leagueId, stockId, side, 1, requestId);
                    return null;
                } catch (NaspiBizException e) {
                    return e.getErrorCode();
                }
            });
        }
        return tasks;
    }

    private static List<ErrorCode> callTogether(List<Callable<ErrorCode>> tasks)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<ErrorCode>> futures = new ArrayList<>();
            for (Callable<ErrorCode> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<ErrorCode> results = new ArrayList<>();
            for (Future<ErrorCode> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private Account account() {
        return tx.execute(status -> entityManager.createQuery(
                        "select a from Account a where a.playerId = :p", Account.class)
                .setParameter("p", playerId).getSingleResult());
    }

    private long quantity() {
        return tx.execute(status -> entityManager.createQuery(
                        "select h.quantity from Holding h where h.playerId = :p", Long.class)
                .setParameter("p", playerId).getSingleResult());
    }

    private List<Trade> executed() {
        return tx.execute(status -> entityManager.createQuery(
                "select t from Trade t order by t.id", Trade.class).getResultList());
    }
}
