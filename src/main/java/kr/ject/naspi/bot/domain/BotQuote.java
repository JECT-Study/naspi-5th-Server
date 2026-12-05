package kr.ject.naspi.bot.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 유동성 봇의 종목별 직전 호가 산정 기준 가격 (ERD: bot_quote). 리그당 종목마다 한 행이다.
 *
 * <p>리그 시작 초기 주문에서 시초가 10,000원으로 만들고, 이후 거래일 전환 주문과 정기 실행이 갱신한다.
 */
@Entity
@Table(name = "bot_quote",
        uniqueConstraints = @UniqueConstraint(name = "uk_bot_quote_league_stock",
                columnNames = {"league_id", "stock_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotQuote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "stock_id", nullable = false)
    private Long stockId;

    @Column(name = "bot_player_id", nullable = false)
    private Long botPlayerId;

    /** 직전 호가 산정 기준 가격 (원). */
    @Column(name = "reference_price", nullable = false)
    private long referencePrice;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    private BotQuote(long leagueId, long stockId, long botPlayerId, long referencePrice,
            LocalDateTime updatedAt) {
        this.leagueId = leagueId;
        this.stockId = stockId;
        this.botPlayerId = botPlayerId;
        this.referencePrice = referencePrice;
        this.updatedAt = updatedAt;
    }

    /**
     * 종목의 호가 산정 기준 가격을 처음 기록한다.
     *
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param botPlayerId 봇 플레이어 ID
     * @param referencePrice 호가 산정 기준 가격 (원)
     * @param updatedAt 기록 시각
     * @return 새 기록
     */
    public static BotQuote open(long leagueId, long stockId, long botPlayerId,
            long referencePrice, LocalDateTime updatedAt) {
        return new BotQuote(leagueId, stockId, botPlayerId, referencePrice, updatedAt);
    }

    /**
     * 정기 실행 결과를 기록한다. 기준 가격이 같아도 갱신 시각은 실행 기록으로 남긴다.
     *
     * @param referencePrice 이번 호가 산정 기준 가격 (원)
     * @param updatedAt 실행 시각
     */
    public void refresh(long referencePrice, LocalDateTime updatedAt) {
        this.referencePrice = referencePrice;
        this.updatedAt = updatedAt;
    }
}
