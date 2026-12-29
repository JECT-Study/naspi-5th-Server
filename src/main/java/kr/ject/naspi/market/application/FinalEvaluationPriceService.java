package kr.ject.naspi.market.application;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 종료 평가 가격 (MKT-07).
 *
 * <p>정책 (docs/policies/v1/domain/league.md "리그 결과"): 종료 시점의 현재가를 적용한다. 종료 상태로 전환되기
 * 전까지 발행된 뉴스를 주가에 반영하고 그 뒤에는 발행하지 않으므로, 종료 상태인 리그의 현재가가 종료 시점의
 * 현재가다. 집계가 늦어지거나 다시 실행돼도 값이 같다.
 *
 * <p>최종 결과에 쓰는 값이므로 1초 주기로 갱신되는 현재가 캐시가 아니라 저장된 현재가를 읽는다.
 */
@Service
@RequiredArgsConstructor
public class FinalEvaluationPriceService {

    private final StockRepository stockRepository;

    /**
     * 종료 상태인 리그 모든 종목의 종료 평가 가격을 구한다.
     *
     * @param leagueId 리그 ID
     * @return 종목 ID → 1주당 원. 리그의 모든 종목이며 종목 ID 순이다
     * @throws IllegalStateException 현재가가 없는 종목이 있는 경우 (리그 시작이 시초가를 정하므로 불변식 위반)
     */
    @Transactional(readOnly = true)
    public Map<Long, Long> getFinalEvaluationPrices(long leagueId) {
        List<Stock> stocks = stockRepository.findAllByLeagueId(leagueId).stream()
                .sorted(Comparator.comparing(Stock::getId))
                .toList();
        Map<Long, Long> prices = new LinkedHashMap<>();
        for (Stock stock : stocks) {
            if (stock.getCurrentPrice() == null) {
                throw new IllegalStateException("종료 평가에 필요한 현재가가 없습니다: leagueId="
                        + leagueId + ", stockId=" + stock.getId());
            }
            prices.put(stock.getId(), stock.getCurrentPrice());
        }
        return prices;
    }
}
