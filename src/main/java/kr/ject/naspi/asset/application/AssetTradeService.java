package kr.ject.naspi.asset.application;

import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.AccountRepository;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.asset.domain.HoldingRepository;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 현재가 매수·매도 정산 (AST-03, AST-04, AST-05). trade가 체결과 같은 트랜잭션에서 호출한다.
 *
 * <p>정책 (docs/policies/v1/domain/asset.md "주문 가능 자산 및 정산"): 거래 상대 없이 주문자의 자산만 정산한다. 매수는
 * 현금이 줄고 주식이 늘며, 매도는 주식이 줄고 현금이 는다. 자산이 부족하면 수량을 줄이지 않고 거절한다.
 *
 * <p>호출하는 트랜잭션은 리그 락을 먼저 잡아야 한다. 그 안에서 계좌, 보유 주식 순으로 잠근다.
 */
@Service
@RequiredArgsConstructor
public class AssetTradeService {

    private final AccountRepository accountRepository;
    private final HoldingRepository holdingRepository;

    /**
     * 매수를 정산한다.
     *
     * @param leagueId 리그 ID
     * @param playerId 매수하는 플레이어 ID
     * @param stockId 종목 ID
     * @param price 체결가 (원)
     * @param quantity 체결 수량 (주)
     * @throws NaspiBizException 현금이 부족하거나 탈퇴한 참여자인 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void buy(long leagueId, long playerId, long stockId, long price, long quantity) {
        lockAccount(leagueId, playerId).pay(price, quantity);
        lockHolding(leagueId, playerId, stockId).settleBuy(price, quantity);
    }

    /**
     * 매도를 정산한다.
     *
     * @param leagueId 리그 ID
     * @param playerId 매도하는 플레이어 ID
     * @param stockId 종목 ID
     * @param price 체결가 (원)
     * @param quantity 체결 수량 (주)
     * @throws NaspiBizException 보유 수량이 부족하거나 탈퇴한 참여자인 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sell(long leagueId, long playerId, long stockId, long price, long quantity) {
        Account account = lockAccount(leagueId, playerId);
        account.ensureTradable();
        lockHolding(leagueId, playerId, stockId).sell(quantity);
        account.settleSell(price, quantity);
    }

    private Account lockAccount(long leagueId, long playerId) {
        return accountRepository.findWithLockByLeagueIdAndPlayerId(leagueId, playerId)
                .orElseThrow(() -> new NaspiRuntimeException(
                        "정산할 계좌가 없습니다: leagueId=" + leagueId + ", playerId=" + playerId));
    }

    private Holding lockHolding(long leagueId, long playerId, long stockId) {
        // 초기 배분에서 모든 참여자가 리그의 모든 종목을 받으므로 보유 주식 행은 항상 있다 (AST-01).
        return holdingRepository
                .findWithLockByLeagueIdAndPlayerIdAndStockId(leagueId, playerId, stockId)
                .orElseThrow(() -> new NaspiRuntimeException("정산할 보유 주식이 없습니다: leagueId="
                        + leagueId + ", playerId=" + playerId + ", stockId=" + stockId));
    }
}
