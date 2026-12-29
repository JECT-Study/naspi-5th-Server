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

    /** 참여자 4명: 종목당 950 ÷ 4 = 237주씩. */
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
    @DisplayName("리그가 시작되면 모든 참여자에게 계좌와 초기 현금을 배분한다")
    void allocatesAccounts() {
        service.allocate(LEAGUE_ID, LISTINGS);

        // 237 × 4 = 948주 → 현금 1억 - 948 × 100,000 = 520만 원
        assertThat(accountRepository.findAllByLeagueId(LEAGUE_ID))
                .extracting(Account::getPlayerId, Account::getDeposit)
                .containsExactlyInAnyOrder(
                        tuple(1L, 5_200_000L), tuple(2L, 5_200_000L),
                        tuple(3L, 5_200_000L), tuple(4L, 5_200_000L));
    }

    @Test
    @DisplayName("리그가 시작되면 모든 참여자에게 모든 종목의 주식을 같은 수량으로 배분한다")
    void allocatesHoldings() {
        service.allocate(LEAGUE_ID, LISTINGS);

        List<Holding> holdings = holdingRepository.findAllByLeagueId(LEAGUE_ID);
        assertThat(holdings).hasSize(16)
                .allSatisfy(holding -> assertThat(holding.isInherited()).isFalse());
        assertThat(holdings)
                .filteredOn(holding -> holding.getStockId() == 101L)
                .extracting(Holding::getPlayerId, Holding::getQuantity)
                .containsExactlyInAnyOrder(
                        tuple(1L, 237L), tuple(2L, 237L), tuple(3L, 237L), tuple(4L, 237L));
    }

    @Test
    @DisplayName("초기 배분 주식의 매입 금액은 배분 수량 × 시초가 100,000원이다")
    void allocatesPurchaseAmount() {
        service.allocate(LEAGUE_ID, LISTINGS);

        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID))
                .allSatisfy(holding -> assertThat(holding.getPurchaseAmount())
                        .isEqualTo(holding.getQuantity() * 100_000));
    }

    @Test
    @DisplayName("이미 초기 자산이 배분된 리그에는 다시 배분하지 않는다")
    void rejectsDuplicateAllocation() {
        service.allocate(LEAGUE_ID, LISTINGS);

        assertThatThrownBy(() -> service.allocate(LEAGUE_ID, LISTINGS))
                .isInstanceOf(NaspiRuntimeException.class);
        assertThat(accountRepository.findAllByLeagueId(LEAGUE_ID)).hasSize(4);
        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID)).hasSize(16);
    }

    @Test
    @DisplayName("배분 조건에 맞지 않으면 어떤 참여자에게도 자산을 배분하지 않는다")
    void allocatesNothingOnInvalidListings() {
        List<ListedStock> invalid = List.of(
                new ListedStock(101, 1), new ListedStock(102, 1), new ListedStock(103, 3));

        assertThatThrownBy(() -> service.allocate(LEAGUE_ID, invalid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(accountRepository.existsByLeagueId(LEAGUE_ID)).isFalse();
        assertThat(holdingRepository.findAllByLeagueId(LEAGUE_ID)).isEmpty();
    }
}
