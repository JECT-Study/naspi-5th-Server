package kr.ject.naspi.asset.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.MemberPlayer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.BDDMockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("test")
@DataJpaTest
@Import(AssetWithdrawalService.class)
class AssetWithdrawalServiceTest {

    private static final long LEAGUE_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 22, 9, 0);

    @Autowired
    private AssetWithdrawalService service;

    @Autowired
    private TestEntityManager entityManager;

    @MockitoBean
    private LeagueQueryService leagueQueryService;

    @Test
    @DisplayName("탈퇴하면 진행 중인 리그의 현금과 모든 종목의 보유 주식이 소멸된다")
    void discardCashAndHoldings() {
        final Account account = entityManager.persist(Account.open(LEAGUE_ID, 10L, 1_000_000));
        final Holding own = entityManager.persist(Holding.allocate(LEAGUE_ID, 10L, 100L, 2_500));
        final Holding other = entityManager.persist(Holding.allocate(LEAGUE_ID, 10L, 101L, 625));

        service.discardAssets(LEAGUE_ID, 10L);
        entityManager.flush();
        entityManager.clear();

        Account reloaded = entityManager.find(Account.class, account.getId());
        assertThat(reloaded.getDeposit()).isZero();
        assertThat(reloaded.isWithdrawn()).isTrue();
        Holding reloadedOwn = entityManager.find(Holding.class, own.getId());
        assertThat(reloadedOwn.getQuantity()).isZero();
        assertThat(reloadedOwn.getPurchaseAmount()).isZero();
        assertThat(entityManager.find(Holding.class, other.getId()).getQuantity()).isZero();
    }

    @Test
    @DisplayName("탈퇴자의 주식이 소멸해도 다른 참여자의 보유 주식은 그대로다")
    void keepsOtherPlayersHoldings() {
        entityManager.persist(Account.open(LEAGUE_ID, 10L, 1_000_000));
        entityManager.persist(Holding.allocate(LEAGUE_ID, 10L, 100L, 316));
        final Holding other = entityManager.persist(Holding.allocate(LEAGUE_ID, 11L, 100L, 316));

        service.discardAssets(LEAGUE_ID, 10L);
        entityManager.flush();
        entityManager.clear();

        Holding reloaded = entityManager.find(Holding.class, other.getId());
        assertThat(reloaded.getQuantity()).isEqualTo(316);
        assertThat(reloaded.getPurchaseAmount()).isEqualTo(31_600_000);
    }

    @Test
    @DisplayName("탈퇴 회원이 참여한 진행 중인 모든 리그의 현금과 보유 주식이 소멸된다")
    void discardAllLeaguesOfMember() {
        final Account first = entityManager.persist(Account.open(1L, 10L, 1_000_000));
        final Account second = entityManager.persist(Account.open(2L, 20L, 500_000));
        final Account other = entityManager.persist(Account.open(1L, 11L, 700_000));
        final Holding firstHolding = entityManager.persist(Holding.allocate(1L, 10L, 100L, 316));
        final Holding secondHolding = entityManager.persist(Holding.allocate(2L, 20L, 200L, 95));
        BDDMockito.given(leagueQueryService.findStartedPlayersOfMember(7L))
                .willReturn(List.of(new MemberPlayer(1L, 10L), new MemberPlayer(2L, 20L)));

        service.discardAssetsOfMember(7L, NOW);
        entityManager.flush();
        entityManager.clear();

        assertThat(entityManager.find(Account.class, first.getId()).getDeposit()).isZero();
        assertThat(entityManager.find(Account.class, second.getId()).getDeposit()).isZero();
        assertThat(entityManager.find(Holding.class, firstHolding.getId()).getQuantity()).isZero();
        assertThat(entityManager.find(Holding.class, secondHolding.getId()).getQuantity()).isZero();
        Account reloadedOther = entityManager.find(Account.class, other.getId());
        assertThat(reloadedOther.getDeposit()).isEqualTo(700_000);
        assertThat(reloadedOther.isWithdrawn()).isFalse();
    }

    @Test
    @DisplayName("종료 시각이 지난 리그에서 탈퇴하면 현금과 보유 주식은 유지되고 거래만 막힌다")
    void keepAssetsWhenLeagueEndDue() {
        final Account ended = entityManager.persist(Account.open(1L, 10L, 1_000_000));
        final Holding endedHolding = entityManager.persist(Holding.allocate(1L, 10L, 100L, 316));
        final Account ongoing = entityManager.persist(Account.open(2L, 20L, 500_000));
        BDDMockito.given(leagueQueryService.findStartedPlayersOfMember(7L))
                .willReturn(List.of(new MemberPlayer(1L, 10L), new MemberPlayer(2L, 20L)));
        BDDMockito.given(leagueQueryService.isEndDue(1L, NOW)).willReturn(true);

        service.discardAssetsOfMember(7L, NOW);
        entityManager.flush();
        entityManager.clear();

        Account reloaded = entityManager.find(Account.class, ended.getId());
        assertThat(reloaded.getDeposit()).isEqualTo(1_000_000);
        assertThatThrownBy(reloaded::ensureTradable)
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.WITHDRAWN_PLAYER);
        assertThat(entityManager.find(Holding.class, endedHolding.getId()).getQuantity())
                .isEqualTo(316);
        assertThat(entityManager.find(Account.class, ongoing.getId()).getDeposit()).isZero();
    }

    @Test
    @DisplayName("자산이 배분되지 않은 대기실 플레이어는 소멸시킬 자산이 없어도 정상 처리된다")
    void skipPlayerWithoutAccount() {
        BDDMockito.given(leagueQueryService.findStartedPlayersOfMember(7L))
                .willReturn(List.of(new MemberPlayer(3L, 30L)));

        service.discardAssetsOfMember(7L, NOW);

        assertThat(entityManager.getEntityManager()
                .createQuery("select count(a) from Account a", Long.class)
                .getSingleResult()).isZero();
    }
}
