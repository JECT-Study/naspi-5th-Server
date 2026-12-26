package kr.ject.naspi.bot.infra;

import java.time.LocalDateTime;
import java.util.Optional;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.bot.domain.BotQuoteRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@link BotQuoteRepository}의 Spring Data 구현.
 */
interface BotQuoteJpaRepository extends Repository<BotQuote, Long>, BotQuoteRepository {

    @Override
    default Optional<LocalDateTime> findLastRunAt(long leagueId) {
        return Optional.ofNullable(minUpdatedAt(leagueId));
    }

    @Query("select min(q.updatedAt) from BotQuote q where q.leagueId = :leagueId")
    LocalDateTime minUpdatedAt(@Param("leagueId") long leagueId);
}
