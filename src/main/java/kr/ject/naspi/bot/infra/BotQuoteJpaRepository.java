package kr.ject.naspi.bot.infra;

import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.bot.domain.BotQuoteRepository;
import org.springframework.data.repository.Repository;

/**
 * {@link BotQuoteRepository}의 Spring Data 구현.
 */
interface BotQuoteJpaRepository extends Repository<BotQuote, Long>, BotQuoteRepository {
}
