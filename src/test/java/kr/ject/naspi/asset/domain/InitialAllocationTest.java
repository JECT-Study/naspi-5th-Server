package kr.ject.naspi.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.LongStream;
import kr.ject.naspi.asset.domain.InitialAllocation.PlayerAllocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InitialAllocationTest {

    @ParameterizedTest(name = "참여자 {0}명: 종목당 {1}주, 총 {2}주, 현금 {3}원")
    @CsvSource({
        "3, 316, 948, 5200000",
        "4, 237, 948, 5200000",
        "5, 190, 950, 5000000",
        "6, 158, 948, 5200000",
        "7, 135, 945, 5500000",
        "8, 118, 944, 5600000",
        "9, 105, 945, 5500000",
        "10, 95, 950, 5000000",
    })
    @DisplayName("모든 참여자에게 본인 종목을 포함한 모든 종목을 950 ÷ 참여자 수(소수점 버림)씩 배분하고, "
            + "1억 원에서 주식 평가액(1주당 100,000원)을 뺀 나머지를 현금으로 지급한다")
    void allocatesEqually(int playerCount, long sharesPerStock, long totalShares, long cash) {
        List<StockListing> listings = listings(playerCount);

        InitialAllocation allocation = InitialAllocation.calculate(listings);

        // 상장자가 아닌 대상(유동성 봇 등)에게는 배분하지 않는다
        assertThat(allocation.allocations()).extracting(PlayerAllocation::playerId)
                .containsExactlyElementsOf(
                        listings.stream().map(StockListing::listerPlayerId).toList());
        for (PlayerAllocation player : allocation.allocations()) {
            assertThat(player.shares()).hasSize(playerCount)
                    .containsOnlyKeys(listings.stream().map(StockListing::stockId).toList());
            assertThat(player.shares().values()).containsOnly(sharesPerStock);
            assertThat(player.shares().values().stream().mapToLong(Long::longValue).sum())
                    .isEqualTo(totalShares);
            assertThat(player.cash()).isEqualTo(cash);
            assertThat(player.cash() + totalShares * 100_000).isEqualTo(100_000_000);
        }
    }

    @Test
    @DisplayName("상장 종목이 2개 미만이면 배분할 수 없다")
    void tooFewListings() {
        assertThatThrownBy(() -> InitialAllocation.calculate(listings(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InitialAllocation.calculate(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("한 참여자가 2개 이상 종목의 상장자이면 배분할 수 없다")
    void duplicateLister() {
        List<StockListing> listings = List.of(
                new StockListing(1, 10), new StockListing(2, 10), new StockListing(3, 30));

        assertThatThrownBy(() -> InitialAllocation.calculate(listings))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("같은 종목이 중복되면 배분할 수 없다")
    void duplicateStock() {
        List<StockListing> listings = List.of(
                new StockListing(1, 10), new StockListing(1, 20), new StockListing(3, 30));

        assertThatThrownBy(() -> InitialAllocation.calculate(listings))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** 종목 ID 100+i, 상장자 플레이어 ID i. */
    private static List<StockListing> listings(int playerCount) {
        return LongStream.rangeClosed(1, playerCount)
                .mapToObj(i -> new StockListing(100 + i, i))
                .toList();
    }
}
