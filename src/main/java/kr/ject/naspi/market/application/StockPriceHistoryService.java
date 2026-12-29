package kr.ject.naspi.market.application;

import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDailyPriceRepository;
import kr.ject.naspi.market.domain.StockPriceChangeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 현재가 이력 조회.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "차트"): 차트의 시가·고가·저가·종가는 뉴스로 변동한 현재가 이력을 기준으로
 * 한다. 매매는 현재가를 바꾸지 않으므로 이력에 없다.
 */
@Service
@RequiredArgsConstructor
public class StockPriceHistoryService {

    private final StockDailyPriceRepository dailyPriceRepository;
    private final StockPriceChangeRepository priceChangeRepository;

    /**
     * 거래가 열린 종목의 현재가 이력을 조회한다.
     *
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @return 시초가와 반영 순서의 변동 이력
     * @throws IllegalStateException 1일차 시세 행이 없거나 다른 리그의 종목인 경우
     */
    @Transactional(readOnly = true)
    public StockPriceHistory getPriceHistory(long leagueId, long stockId) {
        long openingPrice = dailyPriceRepository
                .findByStockIdAndTradingDay(stockId, StockDailyPrice.FIRST_TRADING_DAY)
                .filter(price -> price.getLeagueId() == leagueId)
                .orElseThrow(() -> new IllegalStateException("1일차 시세가 없습니다: leagueId="
                        + leagueId + ", stockId=" + stockId))
                .getBasePrice();
        return new StockPriceHistory(openingPrice,
                priceChangeRepository.findAllByStockIdOrderByIdAsc(stockId).stream()
                        .map(change -> new StockPriceHistory.Change(change.getTradingDay(),
                                change.getPriceAfter(), change.getChangedAt()))
                        .toList());
    }
}
