package kr.ject.naspi.market.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDailyPrice;
import kr.ject.naspi.market.domain.StockDailyPriceRepository;
import kr.ject.naspi.market.domain.StockPriceChange;
import kr.ject.naspi.market.domain.StockPriceChangeRepository;
import kr.ject.naspi.market.domain.StockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래일 전환 시 종가 확정과 새 거래일 시세 적용 (MKT-06).
 *
 * <p>정책 (docs/policies/v1/domain/market.md "시장", "가격제한폭"): 오전 9시에 직전 거래일의 종가가 확정되고
 * 새 거래일의 기준가와 가격 범위가 적용된다. 종가는 거래일 종료 직전의 현재가이며 거래량과 관계없다.
 * 새 거래일의 기준가는 직전 거래일 종가다.
 *
 * <p>전환은 뉴스 발행과 같은 리그 락을 잡은 트랜잭션에서 일어난다. 09:00 이후 전환 처리 전에 발행된 뉴스는 새
 * 거래일의 변동이므로, 다음 거래일 이후의 첫 변동 직전 가격을 종가로 쓴다. 그런 변동이 없으면 현재가가 종가다.
 *
 * <p>거래량은 새 거래일 행이 0부터 시작하므로 초기화된다. 현재가는 바꾸지 않는다.
 *
 * <p>league 거래일 전환 UseCase가 호출한다. 거래일 번호는 league가 넘긴다. 마지막 거래일의 종가 확정은
 * league 리그 종료 UseCase가 {@link #closeLastTradingDay}로 호출한다.
 */
@Service
@RequiredArgsConstructor
public class StockTradingDayService {

    private final StockRepository stockRepository;
    private final StockDailyPriceRepository dailyPriceRepository;
    private final StockPriceChangeRepository priceChangeRepository;

    /**
     * 마감하는 거래일의 종가를 확정하고 다음 거래일 시세를 만든다. 리그 락을 잡은 전환 트랜잭션 안에서만 호출할 수
     * 있다.
     *
     * @param leagueId 리그 ID
     * @param closingDay 마감하는 거래일 번호 (1~6)
     * @return 리그 전 종목의 확정 종가 (종목 ID별 종가). 거래일별 자산 집계(LEA-18)의 평가 가격으로 쓴다
     * @throws IllegalStateException 종목의 마감 거래일 시세 행이 없거나 현재가가 없는 경우
     * @throws IllegalArgumentException 다음 거래일 번호가 7을 넘는 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Long> changeTradingDay(long leagueId, int closingDay) {
        Map<Long, Long> closes = closeAll(leagueId, closingDay);
        List<StockDailyPrice> nextPrices = closes.entrySet().stream()
                .map(close -> StockDailyPrice.open(leagueId, close.getKey(), closingDay + 1,
                        close.getValue()))
                .toList();
        dailyPriceRepository.saveAll(nextPrices);
        return Map.copyOf(closes);
    }

    /**
     * 리그 종료 시 마지막 거래일의 종가를 확정한다. 다음 거래일 시세는 만들지 않는다. 리그 락을 잡은 종료
     * 트랜잭션 안에서만 호출할 수 있다.
     *
     * <p>종료 처리는 리그 락 안에서 일어나고, 종료 상태 전환 이후에는 뉴스를 발행하지 않으므로 종료 처리 시점의
     * 현재가가 마지막 거래일의 종가다.
     *
     * @param leagueId 리그 ID
     * @param lastDay 마지막 거래일 번호 (7)
     * @throws IllegalStateException 종목의 마지막 거래일 시세 행이 없거나 현재가가 없는 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeLastTradingDay(long leagueId, int lastDay) {
        closeAll(leagueId, lastDay);
    }

    /**
     * 리그 전 종목의 마감하는 거래일 종가를 확정한다.
     *
     * @return 종목 ID별 확정 종가 (종목 조회 순서 유지)
     */
    private Map<Long, Long> closeAll(long leagueId, int closingDay) {
        List<Stock> stocks = stockRepository.findAllByLeagueId(leagueId);
        Map<Long, StockDailyPrice> closingPrices = dailyPriceRepository
                .findAllByLeagueIdAndTradingDay(leagueId, closingDay).stream()
                .collect(Collectors.toMap(StockDailyPrice::getStockId, Function.identity()));
        // 종목별로 마감 거래일이 끝난 뒤의 첫 변동 직전 가격 (ID 순이므로 먼저 나온 값을 남긴다)
        Map<Long, Long> pricesBeforeNextDay = priceChangeRepository
                .findAllByLeagueIdAndTradingDayGreaterThanOrderByIdAsc(leagueId, closingDay)
                .stream()
                .collect(Collectors.toMap(StockPriceChange::getStockId,
                        StockPriceChange::getPriceBefore, (first, later) -> first));
        Map<Long, Long> closes = new LinkedHashMap<>();
        for (Stock stock : stocks) {
            StockDailyPrice closing = closingPrices.get(stock.getId());
            if (closing == null || stock.getCurrentPrice() == null) {
                throw new IllegalStateException("거래일 마감에 필요한 시세가 없습니다: leagueId="
                        + leagueId + ", stockId=" + stock.getId() + ", closingDay=" + closingDay);
            }
            long lastPrice = pricesBeforeNextDay.getOrDefault(
                    stock.getId(), stock.getCurrentPrice());
            closes.put(stock.getId(), closing.close(lastPrice));
        }
        return closes;
    }
}
