package kr.ject.naspi.bot.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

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

    /**
     * 리그의 마지막 완료 실행 시각을 조회한다. 모든 종목을 한 트랜잭션에서 함께 갱신하므로 갱신 시각의
     * 최소값이 마지막으로 완료된 실행이다.
     *
     * @param leagueId 리그 ID
     * @return 마지막 실행 시각. 기록이 없으면 빈 값
     */
    Optional<LocalDateTime> findLastRunAt(long leagueId);
}
