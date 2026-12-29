package kr.ject.naspi.asset.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import kr.ject.naspi.asset.application.PlayerAsset.HoldingAsset;
import kr.ject.naspi.asset.application.PlayerTotalAsset.HoldingTotal;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.domain.StockSnapshot;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@ActiveProfiles("test")
@DataJpaTest
@Import({AssetQueryService.class, StockQueryService.class, LocalStockSnapshotCache.class,
        InitialAssetAllocationService.class})
class AssetQueryServiceTest {

    private static final long LEAGUE_ID = 1L;

    @Autowired
    private AssetQueryService service;

    @Autowired
    private InitialAssetAllocationService allocationService;

    @Autowired
    private TestEntityManager entityManager;

    @MockitoSpyBean
    private StockQueryService stockQueryService;

    @Autowired
    private LocalStockSnapshotCache cache;

    @AfterEach
    void clearCache() {
        cache.replaceAll(Map.of());
    }

    @Test
    @DisplayName("참여자는 현금, 종목별 보유 수량·평가 손익·수익률, 현재가 기준 총자산과 총자산 평가 손익을 조회할 수 있다")
    void getPlayerAsset() {
        // 참여자 3명: 종목당 950 ÷ 3 = 316주씩 → 보유 948주, 현금 520만 원
        long stockA = listStock(1L, "가나다");
        long stockB = listStock(2L, "라마바");
        long stockC = listStock(3L, "사아자");
        allocationService.allocate(LEAGUE_ID, List.of(
                new ListedStock(stockA, 1L), new ListedStock(stockB, 2L),
                new ListedStock(stockC, 3L)));
        setCurrentPrice(stockA, 120_000);
        setCurrentPrice(stockB, 100_000);
        setCurrentPrice(stockC, 90_000);

        PlayerAsset asset = service.getPlayerAsset(LEAGUE_ID, 1L);

        assertThat(asset.deposit()).isEqualTo(5_200_000);
        assertThat(asset.holdings())
                .extracting(HoldingAsset::stockId, HoldingAsset::stockName,
                        HoldingAsset::stockColor, HoldingAsset::treasuryStock,
                        HoldingAsset::quantity, HoldingAsset::currentPrice,
                        HoldingAsset::valuation, HoldingAsset::profit, HoldingAsset::returnRate)
                .containsExactly(
                        tuple(stockA, "가나다", 1, true, 316L, 120_000L, 37_920_000L,
                                6_320_000L, new BigDecimal("20.0")),
                        tuple(stockB, "라마바", 2, false, 316L, 100_000L, 31_600_000L,
                                0L, new BigDecimal("0.0")),
                        tuple(stockC, "사아자", 3, false, 316L, 90_000L, 28_440_000L,
                                -3_160_000L, new BigDecimal("-10.0")));
        assertThat(asset.stockValuation()).isEqualTo(97_960_000);
        assertThat(asset.totalAsset()).isEqualTo(103_160_000);
        assertThat(asset.totalProfit()).isEqualTo(3_160_000);
        assertThat(asset.totalReturnRate()).isEqualTo(new BigDecimal("3.2"));
    }

    @Test
    @DisplayName("초기 자산이 배분되지 않은 참여자는 자산을 조회할 수 없다")
    void assetNotFound() {
        assertThatThrownBy(() -> service.getPlayerAsset(LEAGUE_ID, 1L))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ASSET_NOT_FOUND);
    }

    @Test
    @DisplayName("다른 리그의 자산은 조회되지 않는다")
    void otherLeague() {
        long stockA = listStock(1L, "가나다");
        long stockB = listStock(2L, "라마바");
        allocationService.allocate(LEAGUE_ID, List.of(
                new ListedStock(stockA, 1L), new ListedStock(stockB, 2L)));

        assertThatThrownBy(() -> service.getPlayerAsset(2L, 1L))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ASSET_NOT_FOUND);
    }

    @Test
    @DisplayName("보유 종목의 현재가가 정해지지 않았으면 평가할 수 없다")
    void currentPriceNotSet() {
        long stockA = listStock(1L, "가나다");
        long stockB = listStock(2L, "라마바");
        allocationService.allocate(LEAGUE_ID, List.of(
                new ListedStock(stockA, 1L), new ListedStock(stockB, 2L)));

        assertThatThrownBy(() -> service.getPlayerAsset(LEAGUE_ID, 1L))
                .isInstanceOf(NaspiRuntimeException.class);
    }

    @Test
    @DisplayName("같은 리그 참여자 여러 명의 자산을 한 번에 조회하면 한 명씩 조회한 결과와 같다")
    void getPlayerAssets() {
        startLeagueWithThreePlayers();

        List<PlayerAsset> assets = service.getPlayerAssets(LEAGUE_ID, List.of(3L, 1L, 2L));

        assertThat(assets).extracting(PlayerAsset::playerId).containsExactly(1L, 2L, 3L);
        assertThat(assets).containsExactly(
                service.getPlayerAsset(LEAGUE_ID, 1L),
                service.getPlayerAsset(LEAGUE_ID, 2L),
                service.getPlayerAsset(LEAGUE_ID, 3L));
    }

    @Test
    @DisplayName("여러 명을 조회해도 리그 종목·현재가는 한 번만 조회한다")
    void getPlayerAssetsQueriesStocksOnce() {
        startLeagueWithThreePlayers();
        clearInvocations(stockQueryService);

        service.getPlayerAssets(LEAGUE_ID, List.of(1L, 2L, 3L));

        verify(stockQueryService, times(1)).findAllByLeagueId(anyLong());
    }

    @Test
    @DisplayName("진행 중인 리그의 평가 가격은 DB가 아니라 현재가 캐시 값이다")
    void currentPriceFromCache() {
        long[] stocks = startLeagueWithThreePlayers();
        cache.replaceAll(Map.of(LEAGUE_ID, List.of(
                new StockSnapshot(stocks[0], LEAGUE_ID, "가나다", "소개", 1, 1L, 15_000L),
                new StockSnapshot(stocks[1], LEAGUE_ID, "라마바", "소개", 2, 2L, 10_000L),
                new StockSnapshot(stocks[2], LEAGUE_ID, "사아자", "소개", 3, 3L, 8_000L))));

        PlayerAsset asset = service.getPlayerAssets(LEAGUE_ID, List.of(1L)).get(0);

        assertThat(asset.holdings().get(0).currentPrice()).isEqualTo(15_000);
        assertThat(asset.holdings().get(0).valuation()).isEqualTo(316L * 15_000);
    }

    @Test
    @DisplayName("여러 명을 조회할 때 자산이 없거나 다른 리그인 플레이어는 오류 없이 빠진다")
    void getPlayerAssetsSkipsPlayersWithoutAsset() {
        startLeagueWithThreePlayers();

        List<PlayerAsset> assets = service.getPlayerAssets(LEAGUE_ID, List.of(1L, 1L, 98L));

        assertThat(assets).extracting(PlayerAsset::playerId).containsExactly(1L);
        assertThat(service.getPlayerAssets(2L, List.of(1L, 2L))).isEmpty();
        assertThat(service.getPlayerAssets(LEAGUE_ID, List.of())).isEmpty();
    }

    @Test
    @DisplayName("총자산은 현금과 자사주를 포함한 각 종목 보유 수량 × 호출자가 지정한 평가 가격의 합이다")
    void aggregateTotalAssets() {
        long[] stocks = startLeagueWithThreePlayers();
        Map<Long, Long> prices =
                Map.of(stocks[0], 90_000L, stocks[1], 110_000L, stocks[2], 100_000L);

        List<PlayerTotalAsset> assets = service.aggregateTotalAssets(LEAGUE_ID, prices);

        assertThat(assets).extracting(PlayerTotalAsset::playerId)
                .containsExactly(1L, 2L, 3L);
        // 플레이어 1: 자사주 A 316주 + B 316주 + C 316주, 현금 520만 원
        PlayerTotalAsset first = assets.get(0);
        assertThat(first.deposit()).isEqualTo(5_200_000L);
        assertThat(first.stockValuation())
                .isEqualTo(316L * 90_000 + 316L * 110_000 + 316L * 100_000);
        assertThat(first.totalAsset()).isEqualTo(first.deposit() + first.stockValuation());
        assertThat(first.withdrawn()).isFalse();
        assertThat(first.holdings()).extracting(HoldingTotal::stockId, HoldingTotal::treasuryStock)
                .containsExactly(tuple(stocks[0], true), tuple(stocks[1], false),
                        tuple(stocks[2], false));
        assertThat(assets.get(1).holdings()).filteredOn(HoldingTotal::treasuryStock)
                .extracting(HoldingTotal::stockId).containsExactly(stocks[1]);
        assets.forEach(asset -> assertThat(asset.totalAsset())
                .isEqualTo(asset.deposit() + asset.holdings().stream()
                        .mapToLong(h -> h.quantity() * prices.get(h.stockId())).sum()));
    }

    @Test
    @DisplayName("총자산 집계는 총자산 − 1억 원 손익과 자산 조회와 같은 기준의 수익률을 함께 반환한다")
    void aggregateProfitAndReturnRate() {
        long[] stocks = startLeagueWithThreePlayers();
        // 플레이어 1: 현금 520만 원 + 316주 × (90,000 + 61,200 + 60,000)
        //   = 71,939,200 → 손익 -28,060,800, -28.0608%는 절댓값 기준 반올림으로 -28.1%
        List<PlayerTotalAsset> assets = service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stocks[0], 90_000L, stocks[1], 61_200L, stocks[2], 60_000L));

        PlayerTotalAsset first = assets.get(0);
        assertThat(first.totalAsset()).isEqualTo(71_939_200L);
        assertThat(first.totalProfit()).isEqualTo(-28_060_800L);
        assertThat(first.totalReturnRate()).isEqualTo(new BigDecimal("-28.1"));
        assertThat(assets).allSatisfy(asset ->
                assertThat(asset.totalProfit()).isEqualTo(asset.totalAsset() - 100_000_000L));
    }

    @Test
    @DisplayName("평가 가격은 현재가가 아니라 호출자가 넘긴 가격을 쓴다")
    void aggregateUsesCallerPrices() {
        long[] stocks = startLeagueWithThreePlayers();

        PlayerTotalAsset first = service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stocks[0], 90_000L, stocks[1], 110_000L, stocks[2], 100_000L)).get(0);

        assertThat(first.holdings()).extracting(HoldingTotal::evaluationPrice)
                .containsExactly(90_000L, 110_000L, 100_000L);
        assertThat(first.holdings()).extracting(HoldingTotal::valuation)
                .containsExactly(28_440_000L, 34_760_000L, 31_600_000L);
        assertThat(first.totalAsset()).isEqualTo(5_200_000L + 94_800_000L);
    }

    @Test
    @DisplayName("참여자별 현금, 종목별 보유 수량·평가액, 총자산을 함께 반환한다")
    void aggregateReturnsHoldingDetails() {
        long stockA = listStock(1L, "가나다");
        long stockB = listStock(2L, "라마바");
        allocationService.allocate(LEAGUE_ID, List.of(
                new ListedStock(stockA, 1L), new ListedStock(stockB, 2L)));
        // 종목 A 보유 수량을 모두 0으로 만든다. 수량 0 종목은 결과에서 빠지고 가격도 필요 없다
        entityManager.flush();
        entityManager.getEntityManager()
                .createNativeQuery("update holding set quantity = 0 where stock_id = :id")
                .setParameter("id", stockA)
                .executeUpdate();
        entityManager.clear();

        List<PlayerTotalAsset> assets = service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stockB, 100_000L));

        PlayerTotalAsset second = assets.get(1);
        assertThat(second.holdings()).extracting(HoldingTotal::stockId).containsExactly(stockB);
        assertThat(second.holdings()).allSatisfy(holding ->
                assertThat(holding.valuation())
                        .isEqualTo(holding.quantity() * holding.evaluationPrice()));
        assertThat(second.totalAsset())
                .isEqualTo(second.deposit() + second.stockValuation());
    }

    @Test
    @DisplayName("보유 종목의 평가 가격이 없으면 집계할 수 없다")
    void aggregateMissingPrice() {
        long[] stocks = startLeagueWithThreePlayers();

        assertThatThrownBy(() -> service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stocks[0], 90_000L, stocks[1], 110_000L)))
                .isInstanceOf(NaspiRuntimeException.class);
    }

    @Test
    @DisplayName("초기 자산이 배분되지 않은 리그는 빈 결과를 반환한다")
    void aggregateBeforeAllocation() {
        startLeagueWithThreePlayers();

        assertThat(service.aggregateTotalAssets(2L, Map.of())).isEmpty();
    }

    @Test
    @DisplayName("다른 리그의 자산은 집계에 포함되지 않는다")
    void aggregateOtherLeagueIsolated() {
        long[] stocks = startLeagueWithThreePlayers();
        long otherA = persistStock(2L, 11L, "다른가");
        long otherB = persistStock(2L, 12L, "다른나");
        allocationService.allocate(2L, List.of(
                new ListedStock(otherA, 11L), new ListedStock(otherB, 12L)));

        List<PlayerTotalAsset> assets = service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stocks[0], 90_000L, stocks[1], 110_000L, stocks[2], 100_000L));

        assertThat(assets).extracting(PlayerTotalAsset::playerId)
                .containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("탈퇴한 참여자는 현금과 보유 주식이 모두 0으로 집계되고 탈퇴 여부가 표시된다")
    void aggregateWithdrawnPlayer() {
        final long[] stocks = startLeagueWithThreePlayers();
        Account account = entityManager.getEntityManager()
                .createQuery("select a from Account a where a.leagueId = :l and a.playerId = 1",
                        Account.class)
                .setParameter("l", LEAGUE_ID)
                .getSingleResult();
        account.discardForWithdrawal();
        entityManager.getEntityManager()
                .createQuery("select h from Holding h where h.leagueId = :l and h.playerId = 1",
                        Holding.class)
                .setParameter("l", LEAGUE_ID)
                .getResultList().forEach(Holding::discardForWithdrawal);
        entityManager.flush();
        entityManager.clear();

        PlayerTotalAsset first = service.aggregateTotalAssets(LEAGUE_ID,
                Map.of(stocks[0], 90_000L, stocks[1], 110_000L, stocks[2], 100_000L)).get(0);

        assertThat(first.deposit()).isZero();
        assertThat(first.withdrawn()).isTrue();
        assertThat(first.holdings()).isEmpty();
        assertThat(first.totalAsset()).isZero();
    }

    /** 참여자 3명(플레이어 1·2·3)으로 리그를 시작하고 현재가를 정한다. */
    private long[] startLeagueWithThreePlayers() {
        long stockA = listStock(1L, "가나다");
        long stockB = listStock(2L, "라마바");
        long stockC = listStock(3L, "사아자");
        allocationService.allocate(LEAGUE_ID, List.of(
                new ListedStock(stockA, 1L), new ListedStock(stockB, 2L),
                new ListedStock(stockC, 3L)));
        setCurrentPrice(stockA, 120_000);
        setCurrentPrice(stockB, 100_000);
        setCurrentPrice(stockC, 90_000);
        return new long[] {stockA, stockB, stockC};
    }

    private long listStock(long listerPlayerId, String name) {
        return persistStock(LEAGUE_ID, listerPlayerId, name);
    }

    /** 같은 리그 종목끼리 색이 겹치지 않도록 1~10을 차례로 쓴다. */
    private int colorSeq;

    private int nextColor() {
        return colorSeq++ % 10 + 1;
    }

    private long persistStock(long leagueId, long listerPlayerId, String name) {
        Stock stock = Stock.list(leagueId, listerPlayerId, StockName.of(name),
                StockDescription.of("소개"), nextColor());
        return entityManager.persistAndGetId(stock, Long.class);
    }

    /** 테스트 준비용으로 DB 값을 직접 바꾼다. */
    private void setCurrentPrice(long stockId, long price) {
        entityManager.flush();
        entityManager.getEntityManager()
                .createNativeQuery("update stock set current_price = :price where id = :id")
                .setParameter("price", price)
                .setParameter("id", stockId)
                .executeUpdate();
        entityManager.clear();
    }
}
