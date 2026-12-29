package kr.ject.naspi.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AccountTest {

    @Test
    @DisplayName("매도 체결은 실제 체결 금액만큼 현금을 늘린다")
    void settleSell() {
        Account account = Account.open(1L, 10L, 1_000_000);

        long amount = account.settleSell(9_500, 50);

        assertThat(amount).isEqualTo(475_000);
        assertThat(account.getDeposit()).isEqualTo(1_475_000);
    }

    @Test
    @DisplayName("탈퇴하면 참여자의 현금은 전액 폐기된다")
    void discardForWithdrawal() {
        Account account = Account.open(1L, 10L, 1_000_000);

        long discarded = account.discardForWithdrawal();

        assertThat(discarded).isEqualTo(1_000_000);
        assertThat(account.getDeposit()).isZero();
        assertThat(account.isWithdrawn()).isTrue();
    }

    @Test
    @DisplayName("현금이 0원이어도 탈퇴 처리된다")
    void discardForWithdrawalWithZeroDeposit() {
        Account account = Account.open(1L, 10L, 0);

        assertThat(account.discardForWithdrawal()).isZero();
        assertThat(account.isWithdrawn()).isTrue();
    }

    @Test
    @DisplayName("이미 탈퇴 처리된 계좌는 다시 폐기해도 바뀌지 않는다")
    void discardIsIdempotent() {
        Account account = Account.open(1L, 10L, 1_000_000);
        account.discardForWithdrawal();

        assertThat(account.discardForWithdrawal()).isZero();
        assertThat(account.getDeposit()).isZero();
        assertThat(account.isWithdrawn()).isTrue();
    }

    @Test
    @DisplayName("탈퇴한 참여자의 계좌로는 매도를 정산하지 않는다")
    void rejectSettleAfterWithdrawal() {
        Account account = Account.open(1L, 10L, 1_000_000);
        account.discardForWithdrawal();

        assertThatThrownBy(() -> account.settleSell(100, 1))
                .isInstanceOf(NaspiRuntimeException.class);
        assertThat(account.getDeposit()).isZero();
    }

    @Test
    @DisplayName("현재가 매수는 현재가 × 수량이 보유 현금 이하일 때만 되고, 체결 금액만큼 현금이 준다")
    void pay() {
        Account account = Account.open(1L, 10L, 1_000_000);

        account.pay(100_000, 10);
        assertThat(account.getDeposit()).isZero();

        Account poor = Account.open(1L, 10L, 999_999);
        assertThatThrownBy(() -> poor.pay(100_000, 10))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_DEPOSIT);
        assertThatThrownBy(() -> poor.pay(100_000, Long.MAX_VALUE))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_DEPOSIT);
        assertThat(poor.getDeposit()).isEqualTo(999_999);
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "-100, 1", "100, 0", "100, -1"})
    @DisplayName("체결가와 수량은 양수여야 한다")
    void rejectNonPositive(long price, long quantity) {
        Account account = Account.open(1L, 10L, 1_000_000);

        assertThatThrownBy(() -> account.pay(price, quantity))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.settleSell(price, quantity))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(account.getDeposit()).isEqualTo(1_000_000);
    }

    @Test
    @DisplayName("탈퇴한 참여자는 현재가 매수를 할 수 없다")
    void rejectPayAfterWithdrawal() {
        Account account = Account.open(1L, 10L, 1_000_000);
        account.closeForWithdrawal();

        assertThatThrownBy(() -> account.pay(100, 1))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.WITHDRAWN_PLAYER);
    }
}
