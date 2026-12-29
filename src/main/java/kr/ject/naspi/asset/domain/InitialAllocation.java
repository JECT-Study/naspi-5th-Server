package kr.ject.naspi.asset.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 리그 시작 시 초기 자산(주식·현금) 배분 계산.
 *
 * <p>정책 (docs/policies/v1/domain/asset.md "초기 자산 배분"):
 * <ul>
 *   <li>본인 종목을 포함한 모든 종목을 모든 참여자에게 같은 수량으로 배분한다.
 *       {@code 종목당 1인 배분 수량 = 950 ÷ 참여자 수} (소수점 버림)</li>
 *   <li>{@code 초기 현금 = 1억 원 - 배분받은 전체 주식 수 × 100,000원}</li>
 * </ul>
 */
public final class InitialAllocation {

    /** 참여자 한 명이 배분받는 전체 주식 수의 상한. 참여자 수(= 종목 수)로 나눠 종목당 수량을 정한다. */
    public static final long MAX_SHARES_PER_PLAYER = 950;

    /** 시초가 (1주당 원). */
    public static final long LISTING_PRICE = 100_000;

    /** 시초가 기준 초기 총자산 (원). */
    public static final long INITIAL_TOTAL_ASSET = 100_000_000;

    private final List<PlayerAllocation> allocations;

    private InitialAllocation(List<PlayerAllocation> allocations) {
        this.allocations = allocations;
    }

    /**
     * 상장 종목 목록으로 참여자별 초기 자산을 계산한다.
     *
     * @param listings 리그의 모든 상장 종목 (참여자당 1종목)
     * @return 참여자별 배분 결과
     * @throws IllegalArgumentException 종목이 2개 미만이거나, 종목·상장자가 중복된 경우
     */
    public static InitialAllocation calculate(List<StockListing> listings) {
        validate(listings);

        // 참여자는 1인 1종목을 상장하므로 종목 수가 곧 참여자 수다.
        long sharesPerStock = MAX_SHARES_PER_PLAYER / listings.size();
        Map<Long, Long> shares = listings.stream()
                .collect(Collectors.toMap(StockListing::stockId, listing -> sharesPerStock));

        return new InitialAllocation(listings.stream()
                .map(listing -> PlayerAllocation.of(listing.listerPlayerId(), shares))
                .toList());
    }

    private static void validate(List<StockListing> listings) {
        if (listings == null || listings.size() < 2) {
            throw new IllegalArgumentException("초기 자산 배분에는 상장 종목이 2개 이상 필요합니다.");
        }
        Set<Long> stockIds = new HashSet<>();
        Set<Long> listerIds = new HashSet<>();
        for (StockListing listing : listings) {
            if (!stockIds.add(listing.stockId())) {
                throw new IllegalArgumentException("종목이 중복되었습니다: " + listing.stockId());
            }
            if (!listerIds.add(listing.listerPlayerId())) {
                throw new IllegalArgumentException(
                        "참여자는 1종목만 상장할 수 있습니다: " + listing.listerPlayerId());
            }
        }
    }

    /**
     * 참여자별 배분 결과.
     *
     * @return 상장 종목 목록과 같은 순서의 참여자별 배분 결과
     */
    public List<PlayerAllocation> allocations() {
        return allocations;
    }

    /**
     * 참여자 한 명의 초기 자산.
     *
     * @param playerId 플레이어 ID
     * @param cash 초기 현금 (예수금)
     * @param shares 종목 ID별 배분 주식 수
     */
    public record PlayerAllocation(long playerId, long cash, Map<Long, Long> shares) {

        /**
         * 배분 주식 수로 초기 현금을 계산해 생성한다.
         *
         * @param playerId 플레이어 ID
         * @param shares 종목 ID별 배분 주식 수
         * @return 참여자 배분 결과
         */
        static PlayerAllocation of(long playerId, Map<Long, Long> shares) {
            long totalShares = shares.values().stream().mapToLong(Long::longValue).sum();
            long cash = INITIAL_TOTAL_ASSET - totalShares * LISTING_PRICE;
            return new PlayerAllocation(playerId, cash, Map.copyOf(shares));
        }
    }
}
