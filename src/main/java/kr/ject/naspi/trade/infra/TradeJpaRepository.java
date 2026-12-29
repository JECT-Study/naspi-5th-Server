package kr.ject.naspi.trade.infra;

import java.util.List;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeRepository;
import kr.ject.naspi.trade.domain.VolumePoint;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@link TradeRepository}의 Spring Data 구현.
 */
interface TradeJpaRepository extends Repository<Trade, Long>, TradeRepository {

    @Override
    @Query("""
            select new kr.ject.naspi.trade.domain.VolumePoint(
                t.tradingDay, t.quantity, t.executedAt)
            from Trade t
            where t.stockId = :stockId
            order by t.executedAt asc, t.id asc
            """)
    List<VolumePoint> findVolumesByStockId(@Param("stockId") long stockId);
}
