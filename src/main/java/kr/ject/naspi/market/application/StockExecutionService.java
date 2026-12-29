package kr.ject.naspi.market.application;

import kr.ject.naspi.market.domain.StockDailyPriceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체결 반영. 체결이 발생하면 그 거래일 거래량을 갱신한다.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "시장"): 거래량은 실제 체결 수량의 합계다. 매매는
 * 현재가를 바꾸지 않으며, 현재가는 뉴스 발행으로만 변동한다 ({@link NewsPriceService}).
 *
 * <p>order 체결 흐름이 정산·체결 기록과 같은 트랜잭션에서 체결 1건마다 호출한다
 * (docs/policies/README.md: 체결 시 market 거래량 갱신은 trade가 market을 직접 호출).
 */
@Service
@RequiredArgsConstructor
public class StockExecutionService {

    private final StockDailyPriceRepository dailyPriceRepository;

    /**
     * 체결 1건을 거래일 거래량에 더한다. 시세 행은 리그 시작·거래일 전환이 만들며, 없으면 불변식 위반이다.
     *
     * <p>리그 락을 잡은 체결 트랜잭션 안에서만 호출할 수 있다.
     *
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param tradingDay 체결 기록과 같은 거래일 번호
     * @param quantity 체결 수량 (주)
     * @throws IllegalStateException 그 거래일의 시세 행이 없거나 다른 리그의 종목인 경우 (접수 단계에서 검증된
     *     불변식 위반이므로 체결 트랜잭션 전체가 롤백된다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyExecution(long leagueId, long stockId, int tradingDay,
            long quantity) {
        dailyPriceRepository.findByStockIdAndTradingDay(stockId, tradingDay)
                .filter(price -> price.getLeagueId() == leagueId)
                .orElseThrow(() -> new IllegalStateException(
                        "거래일 시세가 없습니다: leagueId=" + leagueId
                                + ", stockId=" + stockId + ", tradingDay=" + tradingDay))
                .addVolume(quantity);
    }
}
