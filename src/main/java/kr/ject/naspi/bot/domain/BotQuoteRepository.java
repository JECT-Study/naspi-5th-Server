package kr.ject.naspi.bot.domain;

import java.util.List;

/**
 * 봇 호가 기준 가격 저장소. 구현은 infra의 {@code BotQuoteJpaRepository}가 맡는다.
 */
public interface BotQuoteRepository {

    /**
     * 기록을 한 번에 저장한다.
     *
     * @param quotes 기록 목록
     * @return 저장된 기록
     */
    List<BotQuote> saveAll(Iterable<BotQuote> quotes);

    /**
     * 리그의 기록을 조회한다.
     *
     * @param leagueId 리그 ID
     * @return 기록 목록
     */
    List<BotQuote> findAllByLeagueId(long leagueId);
}
