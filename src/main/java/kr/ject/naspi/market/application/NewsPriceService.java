package kr.ject.naspi.market.application;

import kr.ject.naspi.market.domain.NewsPriceMovement;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockPriceChange;
import kr.ject.naspi.market.domain.StockPriceChangeRepository;
import kr.ject.naspi.market.domain.StockRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 뉴스 발행에 따른 주가 변동 (MKT-13).
 *
 * <p>정책 (docs/policies/v1/domain/market.md "주가 변동"): 주가는 뉴스 발행으로만 변동하고, 발행된 모든 뉴스를 발행이
 * 확정된 순서대로 1건씩 반영한다. 하루 변동폭 제한은 없다.
 *
 * <p>contents가 뉴스를 발행하는 트랜잭션에서 직접 호출하므로 발행과 주가 반영은 함께 성공하거나 함께 실패한다. 현재가
 * 캐시는 건드리지 않으며, {@link CurrentPriceRefreshService}가 다음 주기에 DB 값을 읽어 실시간으로 알린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NewsPriceService {

    private final StockRepository stockRepository;
    private final StockPriceChangeRepository priceChangeRepository;

    /**
     * 발행된 뉴스 1건을 종목 현재가에 반영하고 변동 이력을 남긴다.
     *
     * <p>리그 락을 잡은 뉴스 발행 트랜잭션 안에서만 호출할 수 있다. 락이 같은 종목의 반영 순서를 정한다.
     *
     * @param news 발행된 뉴스
     * @throws IllegalStateException 종목이 없거나 다른 리그의 종목이거나 거래가 열리지 않은 경우
     * @throws IllegalArgumentException 강도가 1~99가 아닌 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyNews(PublishedNews news) {
        Stock stock = stockRepository.findById(news.stockId())
                .filter(found -> found.getLeagueId() == news.leagueId())
                .orElseThrow(() -> new IllegalStateException("주가를 반영할 종목을 찾을 수 없습니다: leagueId="
                        + news.leagueId() + ", stockId=" + news.stockId()));
        Long before = stock.getCurrentPrice();
        if (before == null) {
            throw new IllegalStateException("거래가 열리지 않은 종목입니다: stockId=" + news.stockId());
        }
        stock.changePrice(NewsPriceMovement.of(news.strength()).apply(before, news.positive()));
        priceChangeRepository.save(StockPriceChange.record(stock, news.newsId(),
                news.tradingDay(), before, news.publishedAt()));
        log.info("뉴스 주가 반영: stockId={}, newsId={}, before={}, after={}", news.stockId(),
                news.newsId(), before, stock.getCurrentPrice());
    }
}
