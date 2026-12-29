package kr.ject.naspi.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 종목 (ERD: stock). 리그의 참여자가 자신을 종목으로 상장한 것.
 *
 * <p>리그·상장자는 FK 없이 ID로만 참조한다. 같은 리그 안에서 이름은 중복될 수 없고,
 * 상장자(플레이어)는 하나의 종목만 상장할 수 있다. 서비스가 먼저 검증하고 DB 제약이 동시 요청을 막는다.
 * 프로필 색 번호도 같은 리그 안에서 중복될 수 없다.
 */
@Entity
@Table(name = "stock",
        uniqueConstraints = {
            @UniqueConstraint(columnNames = {"league_id", "name"}),
            @UniqueConstraint(name = "uk_stock_league_color", columnNames = {"league_id", "color"})
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Stock {

    /** 시초가 (1주당 원). 모든 종목의 최초 가격이자 최초 거래일의 기준가다. */
    public static final long OPENING_PRICE = 100_000L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "lister_player_id", nullable = false, unique = true)
    private Long listerPlayerId;

    @Embedded
    private StockName name;

    @Embedded
    private StockDescription description;

    /**
     * 현재가 (1주당 원). 상장 시점에는 비어 있고, 리그 시작 시 시초가({@link #open()}), 이후 뉴스가
     * 발행될 때마다 바뀐다({@link #changePrice(long)}).
     *
     * <p>발행량·발행가는 정책상 고정값이라 저장하지 않고 상수로 계산한다 (InitialAllocation).
     */
    @Column(name = "current_price")
    private Long currentPrice;

    /**
     * 프로필 배경 색 번호 (1~10, {@link StockColor}). 색 배정 전에 상장된 기존 종목은 {@code null}이다.
     */
    @Column(name = "color")
    private Integer color;

    private Stock(long leagueId, long listerPlayerId, StockName name,
            StockDescription description, int color) {
        this.leagueId = leagueId;
        this.listerPlayerId = listerPlayerId;
        this.name = name;
        this.description = description;
        this.color = color;
    }

    /**
     * 종목을 상장한다.
     *
     * @param leagueId 리그 ID
     * @param listerPlayerId 상장자 플레이어 ID
     * @param name 종목 이름
     * @param description 종목 소개
     * @param color 프로필 색 번호 (1~10). 같은 리그 안 중복 검사는 호출하는 쪽이 맡는다
     * @return 상장된 종목
     * @throws IllegalArgumentException 색 번호가 1~10 범위를 벗어난 경우
     */
    public static Stock list(long leagueId, long listerPlayerId, StockName name,
            StockDescription description, int color) {
        StockColor.validate(color);
        return new Stock(leagueId, listerPlayerId, name, description, color);
    }

    /**
     * 종목 이름과 소개를 수정한다. 이름 중복 검사는 호출하는 쪽이 맡는다.
     *
     * @param name 새 종목 이름
     * @param description 새 종목 소개
     */
    public void edit(StockName name, StockDescription description) {
        this.name = name;
        this.description = description;
    }

    /**
     * 종목 소개만 수정한다.
     *
     * @param description 새 종목 소개
     */
    public void changeDescription(StockDescription description) {
        this.description = description;
    }

    /**
     * 리그 시작 시 거래를 연다. 현재가를 시초가로 정한다.
     *
     * <p>정책 (docs/policies/v1/domain/market.md "시장"): 모든 종목의 최초 가격은 시초가 1주당 100,000원이고,
     * 첫 뉴스 반영 전 현재가와 최초 거래일의 기준가는 시초가다.
     *
     * @throws IllegalStateException 이미 거래가 열린 종목인 경우
     */
    public void open() {
        if (currentPrice != null) {
            throw new IllegalStateException("이미 거래가 열린 종목입니다: stockId=" + id);
        }
        this.currentPrice = OPENING_PRICE;
    }

    /**
     * 현재가를 바꾼다. 변경 후 가격 계산은 {@link NewsPriceMovement}가 맡는다.
     *
     * <p>정책 (docs/policies/v1/domain/market.md "주가 변동"): 주가는 뉴스 발행으로만 변동하고, 매매로는 바뀌지 않는다.
     *
     * @param price 변경 후 현재가 (1주당 원)
     * @throws IllegalStateException 거래가 열리지 않은 종목인 경우
     * @throws IllegalArgumentException 가격이 0 이하인 경우
     */
    public void changePrice(long price) {
        if (currentPrice == null) {
            throw new IllegalStateException("거래가 열리지 않은 종목입니다: stockId=" + id);
        }
        if (price <= 0) {
            throw new IllegalArgumentException("현재가는 0보다 커야 합니다: " + price);
        }
        this.currentPrice = price;
    }

    /**
     * 종목을 상장한 플레이어인지 확인한다.
     *
     * @param playerId 플레이어 ID
     * @return 상장자이면 {@code true}
     */
    public boolean isListedBy(long playerId) {
        return listerPlayerId == playerId;
    }
}
