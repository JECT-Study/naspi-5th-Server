package kr.ject.naspi.member.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import kr.ject.naspi.asset.application.AssetReservationService;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.league.application.LeagueLeaveUseCase;
import kr.ject.naspi.league.application.LeagueService;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.member.domain.Member;
import kr.ject.naspi.member.domain.MemberName;
import kr.ject.naspi.order.application.OrderClosingTestConfig;
import kr.ject.naspi.order.domain.CancelReason;
import kr.ject.naspi.order.domain.Order;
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

/**
 * 회원 탈퇴 UseCase가 진행 중인 리그의 미체결 주문 취소(ORD-11)와 현금 폐기(AST-07)를 실제 order·asset 서비스로
 * 처리하는지 확인한다. league의 대기실 퇴장·탈퇴 일시 기록은 {@code MemberWithdrawalLeagueTest}가 검증하므로 목으로 둔다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({MemberWithdrawalUseCase.class, MemberService.class, OrderClosingTestConfig.class,
        MemberWithdrawalUseCaseTest.FixedClockConfig.class})
class MemberWithdrawalUseCaseTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 10, 0);
    private static final long PRICE = 9_000;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST);
        }
    }

    @MockitoBean
    private LeagueLeaveUseCase leagueLeaveUseCase;

    @MockitoBean
    private LeagueService leagueService;

    @Autowired
    private MemberWithdrawalUseCase memberWithdrawalUseCase;

    @Autowired
    private AssetReservationService reservationService;

    @Autowired
    private TestEntityManager entityManager;

    private long kakaoId = 1_000L;

    private record Started(long leagueId, long stockId, long withdrawer, long other) {
    }

    @Test
    @DisplayName("회원이 탈퇴하면 참여 중인 모든 리그의 미체결 주문이 회원 탈퇴 사유로 취소되고, 예약 현금·예약 주식·예수금이 0이 되며 보유 수량은 그대로다")
    void withdrawCancelsOpenOrdersAndDiscardsCash() {
        long withdrawer = member("탈퇴자");
        Started first = startedLeague("AAAAAAA", withdrawer);
        Started second = startedLeague("BBBBBBB", withdrawer);
        List<Order> orders = new ArrayList<>();
        for (Started league : List.of(first, second)) {
            orders.add(buy(league, league.withdrawer(), 10));
            orders.add(sell(league, league.withdrawer(), 10));
        }
        Order partial = buy(first, first.withdrawer(), 10);
        partial.fill(3);
        reservationService.releaseCashForBuy(first.leagueId(), first.withdrawer(), PRICE, 3);
        entityManager.flush();

        memberWithdrawalUseCase.withdraw(withdrawer);
        entityManager.flush();

        for (Order order : orders) {
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(order.getCancelReason()).isEqualTo(CancelReason.MEMBER_WITHDRAWN);
        }
        assertThat(partial.filledQuantity()).isEqualTo(3);
        assertThat(partial.canceledQuantity()).isEqualTo(7);
        for (Started league : List.of(first, second)) {
            Account account = account(league, league.withdrawer());
            assertThat(account.getDeposit()).isZero();
            assertThat(account.getReservedDeposit()).isZero();
            Holding holding = holding(league, league.withdrawer());
            assertThat(holding.getQuantity()).isEqualTo(100);
            assertThat(holding.getReservedQuantity()).isZero();
        }
    }

    @Test
    @DisplayName("회원이 탈퇴해도 같은 리그의 다른 참여자의 미체결 주문과 자산은 그대로다")
    void withdrawKeepsOtherPlayers() {
        long withdrawer = member("탈퇴자");
        Started league = startedLeague("AAAAAAA", withdrawer);
        buy(league, league.withdrawer(), 10);
        Order others = buy(league, league.other(), 10);

        memberWithdrawalUseCase.withdraw(withdrawer);
        entityManager.flush();

        assertThat(others.getStatus()).isEqualTo(OrderStatus.PENDING);
        Account account = account(league, league.other());
        assertThat(account.getDeposit()).isEqualTo(1_000_000);
        assertThat(account.getReservedDeposit()).isEqualTo(PRICE * 10);
    }

    /** 탈퇴자·다른 참여자·상장자 3명이 상장을 마친 시작된 리그를 만든다. 종목은 상장자의 것 하나다. */
    private Started startedLeague(String code, long withdrawerMember) {
        League league = entityManager.persistAndFlush(League.create(
                LeagueName.of("리그" + code), InviteCode.of(code), NOW.minusDays(1)));
        long leagueId = league.getId();
        List<Player> players = new ArrayList<>();
        for (long memberId : new long[] {withdrawerMember, member("참여"), member("상장")}) {
            Player player = Player.enter(leagueId, memberId, NOW.minusDays(1));
            player.completeListing(NOW.minusDays(1));
            players.add(entityManager.persist(player));
        }
        entityManager.flush();
        league.start(players, NOW.minusHours(1));
        long withdrawer = players.get(0).getId();
        long other = players.get(1).getId();
        long lister = players.get(2).getId();
        Stock stock = Stock.list(leagueId, lister, StockName.of("종목"),
                StockDescription.of("소개"), 1);
        stock.open();
        long stockId = entityManager.persistAndGetId(stock, Long.class);
        for (long player : new long[] {withdrawer, other, lister}) {
            entityManager.persist(Account.open(leagueId, player, 1_000_000));
            entityManager.persist(Holding.allocate(leagueId, player, stockId,
                    player == lister ? 3_000 : 100));
        }
        entityManager.flush();
        return new Started(leagueId, stockId, withdrawer, other);
    }

    private Order buy(Started league, long playerId, long quantity) {
        Order order = Order.limit(league.leagueId(), playerId, league.stockId(), OrderSide.BUY,
                PRICE, quantity, 1, NOW);
        reservationService.reserveCashForBuy(league.leagueId(), playerId, PRICE, quantity);
        order.recordReservedPrice(PRICE);
        return entityManager.persistAndFlush(order);
    }

    private Order sell(Started league, long playerId, long quantity) {
        Order order = Order.limit(league.leagueId(), playerId, league.stockId(), OrderSide.SELL,
                PRICE, quantity, 1, NOW);
        reservationService.reserveStockForSell(league.leagueId(), playerId, league.stockId(),
                quantity);
        return entityManager.persistAndFlush(order);
    }

    private Account account(Started league, long playerId) {
        return entityManager.getEntityManager().createQuery(
                        "select a from Account a where a.leagueId = :l and a.playerId = :p",
                        Account.class)
                .setParameter("l", league.leagueId()).setParameter("p", playerId)
                .getSingleResult();
    }

    private Holding holding(Started league, long playerId) {
        return entityManager.getEntityManager().createQuery(
                        "select h from Holding h where h.leagueId = :l and h.playerId = :p",
                        Holding.class)
                .setParameter("l", league.leagueId()).setParameter("p", playerId)
                .getSingleResult();
    }

    private long member(String name) {
        Member member = entityManager.persist(
                Member.join(kakaoId++, MemberName.of(name), NOW.minusDays(2)));
        return member.getId();
    }
}
