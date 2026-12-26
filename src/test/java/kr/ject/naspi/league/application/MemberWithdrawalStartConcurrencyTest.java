package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.ject.naspi.asset.application.InitialAssetAllocationService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.bot.application.LiquidityBotInitialOrderService;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.market.application.StockListingService;
import kr.ject.naspi.market.application.StockOpeningService;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.member.application.MemberWithdrawalUseCase;
import kr.ject.naspi.member.domain.Member;
import kr.ject.naspi.member.domain.MemberName;
import kr.ject.naspi.order.application.OrderClosingTestConfig;
import org.junit.jupiter.api.AfterEach;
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
 * 회원 탈퇴와 그 회원이 참여자인 대기실의 리그 시작이 동시에 일어나도, 탈퇴가 시작된 리그의 현금을 빠뜨리지 않고
 * 폐기하는지 검증한다 (ORD-11, AST-07). 각 트랜잭션이 커밋되어야 하므로 테스트 트랜잭션을 쓰지 않는다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({MemberWithdrawalUseCase.class, MemberService.class, LeagueLeaveUseCase.class,
        LeagueStartUseCase.class, LeagueService.class, LeagueCreationUseCase.class,
        InviteCodeIssuer.class, LeagueJoinLimit.class, StockListingService.class,
        StockOpeningService.class, InitialAssetAllocationService.class,
        OrderClosingTestConfig.class, MutableClock.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MemberWithdrawalStartConcurrencyTest {

    /** 리그 시작과 무관한 테스트라 봇 초기 주문 접수는 목으로 대체한다. */
    @MockitoBean
    private LiquidityBotInitialOrderService liquidityBotInitialOrderService;

    @Autowired
    private MemberWithdrawalUseCase memberWithdrawalUseCase;

    @Autowired
    private LeagueStartUseCase leagueStartUseCase;

    @Autowired
    private LeagueCreationUseCase leagueCreationUseCase;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private StockListingService stockListingService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private long kakaoId = 1_000L;

    @AfterEach
    void tearDown() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            entityManager.createQuery("delete from Holding").executeUpdate();
            entityManager.createQuery("delete from Account").executeUpdate();
            entityManager.createQuery("delete from StockDailyPrice").executeUpdate();
            entityManager.createQuery("delete from Stock").executeUpdate();
            entityManager.createQuery("delete from TradingDay").executeUpdate();
            entityManager.createQuery("delete from Player").executeUpdate();
            entityManager.createQuery("delete from League").executeUpdate();
            entityManager.createQuery("delete from Member").executeUpdate();
        });
    }

    @Test
    @DisplayName("회원 탈퇴 중 그 회원이 참여자인 대기실이 시작되어도, 탈퇴는 시작 커밋을 기다려 시작된 리그의 현금을 폐기하고 계좌를 탈퇴 처리한다")
    void withdrawalDuringLeagueStartDiscardsCash() throws Exception {
        long host = member("방장");
        long withdrawer = member("탈퇴자");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피", "소개");
        join(league, withdrawer);
        join(league, member("참여"));
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> start = executor.submit(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                    leagueStartUseCase.start(host, league.leagueId());
                    locked.countDown();
                    // 리그 락을 쥔 채 커밋을 늦춘다 (자산 배분까지 끝났지만 아직 대기실로 보이는 구간)
                    sleep(500);
                }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        memberWithdrawalUseCase.withdraw(withdrawer);
        start.get(30, TimeUnit.SECONDS);
        executor.shutdown();

        Player player = player(league.leagueId(), withdrawer);
        assertThat(player.isWithdrawn()).isTrue();
        Account account = account(player.getId());
        assertThat(account.getDeposit()).isZero();
        assertThat(account.isWithdrawn()).isTrue();
    }

    private void join(CreatedLeague league, long memberId) {
        JoinedLeague joined = leagueService.join(memberId, league.inviteCode());
        stockListingService.list(league.leagueId(), memberId, "종목" + joined.playerId(), "소개");
    }

    private Player player(long leagueId, long memberId) {
        return entityManager.createQuery(
                        "select p from Player p where p.leagueId = :l and p.memberId = :m",
                        Player.class)
                .setParameter("l", leagueId).setParameter("m", memberId)
                .getSingleResult();
    }

    private Account account(long playerId) {
        return entityManager.createQuery(
                        "select a from Account a where a.playerId = :p", Account.class)
                .setParameter("p", playerId)
                .getSingleResult();
    }

    private long member(String name) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            Member member = Member.join(kakaoId++, MemberName.of(name), LocalDateTime.now());
            entityManager.persist(member);
            return member.getId();
        });
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
