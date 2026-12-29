package kr.ject.naspi.market.infra;

import kr.ject.naspi.market.domain.StockPriceChange;
import kr.ject.naspi.market.domain.StockPriceChangeRepository;
import org.springframework.data.repository.Repository;

/**
 * {@link StockPriceChangeRepository}의 Spring Data 구현.
 */
interface StockPriceChangeJpaRepository
        extends Repository<StockPriceChange, Long>, StockPriceChangeRepository {
}
