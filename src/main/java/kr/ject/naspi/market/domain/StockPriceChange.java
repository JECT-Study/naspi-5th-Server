package kr.ject.naspi.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주가 변동 이력 (ERD: stock_price_change). 뉴스 1건이 주가에 반영될 때마다 한 행이다.
 *
 * <p>{@code news_id} 유니크 제약으로 뉴스 1건은 한 번만 반영된다. 최저 주가라 가격이 그대로여도 반영 사실을 남긴다.
 * 리그 락 안에서 저장하므로 같은 종목의 ID 순서가 반영 순서와 같다. 저장한 뒤에는 바꾸지 않는다.
 */
@Entity
@Table(name = "stock_price_change",
        uniqueConstraints = @UniqueConstraint(name = "uk_stock_price_change_news_id",
                columnNames = "news_id"),
        indexes = {
            @Index(name = "idx_stock_price_change_stock_changed",
                    columnList = "stock_id, changed_at, id"),
            @Index(name = "idx_stock_price_change_league_day",
                    columnList = "league_id, trading_day, id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockPriceChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false, updatable = false)
    private Long leagueId;

    @Column(name = "stock_id", nullable = false, updatable = false)
    private Long stockId;

    /** 주가를 바꾼 뉴스. */
    @Column(name = "news_id", nullable = false, updatable = false)
    private Long newsId;

    /** 변동 일시가 속한 거래일 번호 (1~7). */
    @Column(name = "trading_day", nullable = false, updatable = false)
    private int tradingDay;

    /** 변경 전 가격 (원). */
    @Column(name = "price_before", nullable = false, updatable = false)
    private long priceBefore;

    /** 변경 후 가격 (원). */
    @Column(name = "price_after", nullable = false, updatable = false)
    private long priceAfter;

    /** 변동 일시 (KST). 뉴스 발행 일시와 같다. */
    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    private StockPriceChange(Stock stock, long newsId, int tradingDay, long priceBefore,
            LocalDateTime changedAt) {
        this.leagueId = stock.getLeagueId();
        this.stockId = stock.getId();
        this.newsId = newsId;
        this.tradingDay = tradingDay;
        this.priceBefore = priceBefore;
        this.priceAfter = stock.getCurrentPrice();
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt");
    }

    /**
     * 현재가를 바꾼 종목의 변동 이력을 만든다.
     *
     * @param stock 현재가가 이미 바뀐 종목
     * @param newsId 주가를 바꾼 뉴스 ID
     * @param tradingDay 변동 일시가 속한 거래일 번호
     * @param priceBefore 변경 전 가격 (원)
     * @param changedAt 변동 일시
     * @return 변동 이력 (저장 전)
     */
    public static StockPriceChange record(Stock stock, long newsId, int tradingDay,
            long priceBefore, LocalDateTime changedAt) {
        return new StockPriceChange(stock, newsId, tradingDay, priceBefore, changedAt);
    }
}
