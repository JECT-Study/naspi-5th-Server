package kr.ject.naspi.asset.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.AccountRepository;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.asset.domain.HoldingRepository;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@DataJpaTest
@Import(InitialAssetAllocationService.class)
class InitialAssetAllocationServiceTest {

    private static final long LEAGUE_ID = 1L;

    private static final long BOT_ID = 99L;

    /** 참여자 4명 + 봇: 다른 참여자와 봇에게 625주씩, 잔여 없음. */
    private static final List<ListedStock> LISTINGS = List.of(
            new ListedStock(101, 1), new ListedStock(102, 2),
            new ListedStock(103, 3), new ListedStock(104, 4));

    @Autowired
    private InitialAssetAllocationService service;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private HoldingRepository holdingRepository;

    @Test
    @DisplayName("리그가 시작되면 모든 참여자와 유동성 봇에게 계좌와 초기 현금을 배분한다")
    void allocatesAccounts() {
        service.allocate(LEAGUE_ID, LISTINGS, BOT_ID);

        // 사용자: 2,500 + 625 × 3 = 4,375주 → 현금 1억 - 4,375 × 10,000 = 5,625만 원
        // 봇: 625 × 4 = 2,500주 → 현금 7,500만 원
        assertThat(accountRepository.findAllByLeagueId(LEAGUE_ID))
                .extracting(Account::getPlayerId, Account::getDeposit,
                        Account::getReservedDeposit)
                .containsExactlyInAnyOrder(
                        tuple(1L, 56_250_000L, 0L), tuple(2L, 56_250_000L, 0L),
                        tuple(3L, 56_250_000L, 0L), tuple(4L, 56_250_000L, 0L),
                        tuple(BOT_ID, 75_000_000L, 0L));
    }

    @Test
    @DisplayName("리그가 시작되면 모든 참여자와 유동성 봇에게 모든 종목의 주식을 배분한다")
    void allocatesHoldings() {
        service.allocate(LEAGUE_ID, LISTINGS, BOT_ID);

        List<Holding> holdings = holdingRepository.findAllByLeagueId(LEAGUE_ID);
        assertThat(holdings).hasSize(20)
                .allSatisfy(holding -> {
                    assertThat(holding.getReservedQuantity()).isZero();
                    assertThat(holding.isInherited()).isFalse();
                });
        assertThat(holdings)
                .filteredOn(holding -> holding.getStockId() == 101L)
                .extracting(Holding::getPlayerId, Holding::getQuantity)
                .containsExactlyInAnyOrder(
                        tuple(1L, 2_500L), tuple(2L, 625L), tuple(3L, 625L), tuple(4L, 625L),
                        tuple(BOT_ID, 625L));
    }

    @Test
    @DisplayName("초기 배분 주식의 매입 금액은 배분 수량 × 시초가 10,000원이다")
    void allocatesPurchaseAmount() {
        service.allocate(LEAGUE_ID, LISTINGS, BOT_ID);

        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID))
                .allSatisfy(holding -> assertThat(holding.getPurchaseAmount())
                        .isEqualTo(holding.getQuantity() * 10_000));
    }

    @Test
    @DisplayName("이미 초기 자산이 배분된 리그에는 다시 배분하지 않는다")
    void rejectsDuplicateAllocation() {
        service.allocate(LEAGUE_ID, LISTINGS, BOT_ID);

        assertThatThrownBy(() -> service.allocate(LEAGUE_ID, LISTINGS, BOT_ID))
                .isInstanceOf(NaspiRuntimeException.class);
        assertThat(accountRepository.findAllByLeagueId(LEAGUE_ID)).hasSize(5);
        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID)).hasSize(20);
    }

    @Test
    @DisplayName("배분 조건에 맞지 않으면 어떤 참여자와 봇에게도 자산을 배분하지 않는다")
    void allocatesNothingOnInvalidListings() {
        List<ListedStock> invalid = List.of(
                new ListedStock(101, 1), new ListedStock(102, 1), new ListedStock(103, 3));

        assertThatThrownBy(() -> service.allocate(LEAGUE_ID, invalid, BOT_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(accountRepository.existsByLeagueId(LEAGUE_ID)).isFalse();
        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID)).isEmpty();
    }
}
