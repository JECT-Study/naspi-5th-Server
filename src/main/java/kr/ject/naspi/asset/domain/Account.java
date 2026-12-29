package kr.ject.naspi.asset.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 현금 계좌 (ERD: account). 플레이어당 1개.
 *
 * <p>주문은 즉시 체결되므로 예수금 전액이 주문 가능 현금이다.
 */
@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "player_id", nullable = false, unique = true)
    private Long playerId;

    @Column(name = "deposit", nullable = false)
    private long deposit;

    /** 회원이 탈퇴한 계좌 여부. 탈퇴한 참여자는 더 이상 거래할 수 없다. */
    @Column(name = "withdrawn", nullable = false, columnDefinition = "boolean default false")
    private boolean withdrawn;

    private Account(long leagueId, long playerId, long deposit) {
        this.leagueId = leagueId;
        this.playerId = playerId;
        this.deposit = deposit;
        this.withdrawn = false;
    }

    /**
     * 초기 현금으로 계좌를 개설한다.
     *
     * @param leagueId 리그 ID
     * @param playerId 플레이어 ID
     * @param initialCash 초기 현금
     * @return 계좌
     */
    public static Account open(long leagueId, long playerId, long initialCash) {
        if (initialCash < 0) {
            throw new IllegalArgumentException("초기 현금은 음수일 수 없습니다: " + initialCash);
        }
        return new Account(leagueId, playerId, initialCash);
    }

    /**
     * 매도 체결을 정산한다. 실제 체결 금액 {@code 체결가 × 체결 수량}만큼 현금을 늘린다.
     * 호출하는 쪽은 계좌를 락으로 조회해야 한다.
     *
     * @param price 체결가. 양수
     * @param quantity 체결 수량. 양수
     * @return 실제 체결 금액
     * @throws IllegalArgumentException 가격이나 수량이 0 이하인 경우
     * @throws NaspiRuntimeException 탈퇴한 참여자의 계좌인 경우 (데이터 오류)
     */
    public long settleSell(long price, long quantity) {
        if (price <= 0 || quantity <= 0) {
            throw new IllegalArgumentException(
                    "가격과 수량은 양수여야 합니다: price=" + price + ", quantity=" + quantity);
        }
        ensureNotWithdrawnForSettlement();
        long amount = Math.multiplyExact(price, quantity);
        deposit = Math.addExact(deposit, amount);
        return amount;
    }

    /**
     * 현재가 매수의 체결 금액 {@code 체결가 × 수량}만큼 현금을 줄인다. 보유 현금보다 많으면 거절한다
     * (docs/policies/v1/domain/asset.md "주문 가능 자산 및 정산"). 호출하는 쪽은 계좌를 락으로 조회해야 한다.
     *
     * @param price 체결가. 양수
     * @param quantity 체결 수량. 양수
     * @throws IllegalArgumentException 가격이나 수량이 0 이하인 경우
     * @throws NaspiBizException 현금이 부족한 경우 ({@link ErrorCode#INSUFFICIENT_DEPOSIT}),
     *     탈퇴한 참여자인 경우 ({@link ErrorCode#WITHDRAWN_PLAYER})
     */
    public void pay(long price, long quantity) {
        if (price <= 0 || quantity <= 0) {
            throw new IllegalArgumentException(
                    "가격과 수량은 양수여야 합니다: price=" + price + ", quantity=" + quantity);
        }
        ensureTradable();
        // 곱하기 전에 나눗셈으로 비교해 가격 × 수량이 long 범위를 넘는 경우도 함께 거절한다.
        if (quantity > deposit / price) {
            throw new NaspiBizException(ErrorCode.INSUFFICIENT_DEPOSIT);
        }
        deposit -= price * quantity;
    }

    /**
     * 회원 탈퇴로 현금을 폐기한다 (docs/policies/v1/domain/member.md "회원 탈퇴"). 예수금을 0으로 만들고
     * 탈퇴 처리해 이후 거래를 막는다.
     * 이미 탈퇴 처리된 계좌는 아무것도 바꾸지 않는다. 호출하는 쪽은 계좌를 락으로 조회해야 한다.
     *
     * @return 폐기한 현금. 이미 탈퇴 처리된 계좌면 0
     */
    public long discardForWithdrawal() {
        if (withdrawn) {
            return 0;
        }
        closeForWithdrawal();
        long discarded = deposit;
        deposit = 0;
        return discarded;
    }

    /**
     * 현금은 그대로 두고 탈퇴 처리해 이후 거래만 막는다. 리그 종료 시각이 지난 뒤의 탈퇴는 종료 후 탈퇴라
     * 최종 결과에 자산이 그대로 반영되어야 한다 (docs/policies/v1/domain/member.md "회원 탈퇴").
     * 호출하는 쪽은 계좌를 락으로 조회해야 한다.
     */
    public void closeForWithdrawal() {
        withdrawn = true;
    }

    /**
     * 거래할 수 있는 계좌인지 확인한다.
     *
     * @throws NaspiBizException 탈퇴한 참여자인 경우 ({@link ErrorCode#WITHDRAWN_PLAYER})
     */
    public void ensureTradable() {
        if (withdrawn) {
            throw new NaspiBizException(ErrorCode.WITHDRAWN_PLAYER);
        }
    }

    /** 거래 가능 여부는 정산 전에 확인하므로 여기까지 온 탈퇴 계좌의 정산은 데이터 오류다. */
    private void ensureNotWithdrawnForSettlement() {
        if (withdrawn) {
            throw new NaspiRuntimeException("탈퇴한 참여자의 계좌는 정산할 수 없습니다: playerId=" + playerId);
        }
    }
}
