package kr.ject.naspi.market.domain;

import java.util.List;

/**
 * 주가 변동 이력 저장소. 구현은 infra의 {@code StockPriceChangeJpaRepository}가 맡는다.
 */
public interface StockPriceChangeRepository {

    /**
     * 변동 이력을 저장한다.
     *
     * @param change 변동 이력
     * @return 저장된 변동 이력 (ID 발급됨)
     */
    StockPriceChange save(StockPriceChange change);

    /**
     * 리그 전 종목에서 주어진 거래일보다 뒤 거래일에 일어난 변동을 반영 순서(ID)대로 조회한다.
     *
     * @param leagueId 리그 ID
     * @param tradingDay 기준 거래일 번호 (이 거래일의 변동은 포함하지 않는다)
     * @return 변동 이력 (없으면 빈 목록)
     */
    List<StockPriceChange> findAllByLeagueIdAndTradingDayGreaterThanOrderByIdAsc(
            long leagueId, int tradingDay);

    /**
     * 종목의 변동 이력 전체를 반영 순서(ID)대로 조회한다.
     *
     * @param stockId 종목 ID
     * @return 변동 이력 (없으면 빈 목록)
     */
    List<StockPriceChange> findAllByStockIdOrderByIdAsc(long stockId);
}
