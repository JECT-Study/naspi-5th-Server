package kr.ject.naspi.contents.application;

import java.time.LocalDateTime;
import java.util.Optional;
import kr.ject.naspi.contents.domain.News;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.league.application.LeagueMoment;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.market.application.NewsPriceService;
import kr.ject.naspi.market.application.PublishedNews;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공시·제보 기반 AI 뉴스가 함께 쓰는 발행 확정과 주가 반영.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "주가 변동"): 뉴스는 발행과 동시에 주가에 반영하고, 발행이 확정된
 * 순서대로 1건씩 반영한다. 종료 상태로 전환된 리그에서는 뉴스를 발행하지 않는다.
 *
 * <p>트랜잭션은 호출하는 서비스가 연다. {@link #begin}이 리그 락을 잡으므로 뉴스를 조회하기 전에 먼저 호출한다.
 */
@Component
@RequiredArgsConstructor
class NewsPublisher {

    /** 종료된 리그라 발행하지 못한 뉴스의 실패 원인 (로그용). */
    static final String LEAGUE_NOT_STARTED = "진행 중인 리그가 아님";

    private final LeagueTradingService leagueTradingService;
    private final NewsPriceService newsPriceService;

    /**
     * 리그 락을 잡고 발행할 수 있는지 확인한다.
     *
     * @param leagueId 리그 ID
     * @return 발행 시각과 거래일. 종료된 리그처럼 발행할 수 없으면 빈 값
     */
    Optional<LeagueMoment> begin(long leagueId) {
        return leagueTradingService.lockIfStarted(leagueId);
    }

    /**
     * 발행된 뉴스를 주가에 반영한다.
     *
     * @param news 발행된 뉴스
     * @param moment {@link #begin}이 돌려준 발행 시각과 거래일
     */
    void applyPrice(News news, LeagueMoment moment) {
        LocalDateTime publishedAt = news.getPublishedAt();
        newsPriceService.applyNews(new PublishedNews(news.getLeagueId(), news.getStockId(),
                news.getId(), news.getSentiment() == NewsSentiment.POSITIVE,
                news.getSentimentPercent(), moment.dayNumber(), publishedAt));
    }
}
