package kr.ject.naspi.asset.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 보유 주식 (ERD: holding). 플레이어·종목당 1개.
 */
@Entity
@Table(name = "holding",
        uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "stock_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Holding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    @Column(name = "stock_id", nullable = false)
    private Long stockId;

    @Column(name = "quantity", nullable = false)
    private long quantity;

    @Column(name = "inherited", nullable = false)
    private boolean inherited;

    /**
     * 매입 금액 (원). 보유 수량 전체를 사는 데 든 금액이며 이동평균법을 따른다
     * (docs/policies/v1/domain/asset.md "자산 조회"). 평가 손익의 기준값이다.
     * 체결 시 {@link #settleBuy}, {@link #sell}에서 갱신한다.
     */
    @Column(name = "purchase_amount", nullable = false)
    private long purchaseAmount;

    private Holding(long leagueId, long playerId, long stockId, long quantity) {
        this.leagueId = leagueId;
        this.playerId = playerId;
        this.stockId = stockId;
        this.quantity = quantity;
        this.inherited = false;
        this.purchaseAmount = Math.multiplyExact(quantity, InitialAllocation.LISTING_PRICE);
    }

    /**
     * 초기 배분 주식으로 보유 주식을 만든다. 매입 금액은 {@code 배분 수량 × 시초가 100,000원}이다.
     *
     * @param leagueId 리그 ID
     * @param playerId 플레이어 ID
     * @param stockId 종목 ID
     * @param quantity 배분 수량
     * @return 보유 주식
     */
    public static Holding allocate(long leagueId, long playerId, long stockId, long quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("배분 수량은 음수일 수 없습니다: " + quantity);
        }
        return new Holding(leagueId, playerId, stockId, quantity);
    }

    /**
     * 매수 체결을 정산한다. 보유 수량을 늘리고 매입 금액에 {@code 체결가 × 체결 수량}을 더한다
     * (docs/policies/v1/domain/asset.md "체결 시 매입 금액 갱신"). 보유 수량이 0이었으면 매입 금액도 0이므로
     * 새로 계산하는 것과 같다. 호출하는 쪽은 보유 주식을 락으로 조회해야 한다.
     *
     * @param price 체결가. 양수
     * @param tradeQuantity 체결 수량. 양수
     * @throws IllegalArgumentException 가격이나 수량이 0 이하인 경우
     */
    public void settleBuy(long price, long tradeQuantity) {
        if (price <= 0 || tradeQuantity <= 0) {
            throw new IllegalArgumentException(
                    "가격과 수량은 양수여야 합니다: price=" + price + ", quantity=" + tradeQuantity);
        }
        quantity = Math.addExact(quantity, tradeQuantity);
        purchaseAmount = Math.addExact(purchaseAmount, Math.multiplyExact(price, tradeQuantity));
    }

    /**
     * 현재가 매도 수량만큼 보유 수량을 줄이고 매입 금액을 비율대로 줄인다. 보유 수량보다 많으면 거절하며, 자사주도
     * 전량 매도할 수 있다 (docs/policies/v1/domain/asset.md "주문 가능 자산 및 정산").
     * 호출하는 쪽은 보유 주식을 락으로 조회해야 한다.
     *
     * @param tradeQuantity 매도 수량. 양수
     * @throws IllegalArgumentException 수량이 0 이하인 경우
     * @throws NaspiBizException 보유 수량이 부족한 경우 ({@link ErrorCode#INSUFFICIENT_QUANTITY})
     */
    public void sell(long tradeQuantity) {
        if (tradeQuantity <= 0) {
            throw new IllegalArgumentException("매도 수량은 양수여야 합니다: " + tradeQuantity);
        }
        if (tradeQuantity > quantity) {
            throw new NaspiBizException(ErrorCode.INSUFFICIENT_QUANTITY);
        }
        reduce(tradeQuantity);
    }

    /** 보유 수량을 줄이고 매입 금액을 매도 후 보유 비율로 줄인다 (원 미만 절사). */
    private void reduce(long tradeQuantity) {
        long remaining = quantity - tradeQuantity;
        purchaseAmount = remaining == 0
                ? 0
                : Math.multiplyExact(purchaseAmount, remaining) / quantity;
        quantity = remaining;
    }

    /**
     * 회원 탈퇴로 보유 주식을 소멸시킨다 (docs/policies/v1/domain/member.md "회원 탈퇴"). 보유 수량과 매입 금액을
     * 0으로 만든다. 다른 참여자에게 넘기지 않는다. 호출하는 쪽은 계좌를 락으로 조회해야 한다.
     */
    public void discardForWithdrawal() {
        quantity = 0;
        purchaseAmount = 0;
    }
}
