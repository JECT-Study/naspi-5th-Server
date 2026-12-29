package kr.ject.naspi.market.application;

import java.time.LocalDateTime;

/**
 * 주가에 반영할 발행된 뉴스.
 *
 * @param leagueId 리그 ID
 * @param stockId 종목 ID
 * @param newsId 뉴스 ID
 * @param positive 호재면 true, 악재면 false
 * @param strength 호재·악재 강도 (1~99%)
 * @param tradingDay 발행 일시가 속한 거래일 번호
 * @param publishedAt 발행 일시
 */
public record PublishedNews(long leagueId, long stockId, long newsId, boolean positive,
        int strength, int tradingDay, LocalDateTime publishedAt) {
}
