package kr.ject.naspi.asset.application;

import java.time.LocalDateTime;
import kr.ject.naspi.asset.domain.Account;
import kr.ject.naspi.asset.domain.AccountRepository;
import kr.ject.naspi.asset.domain.Holding;
import kr.ject.naspi.asset.domain.HoldingRepository;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.MemberPlayer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴 시 자산 처리 (AST-07, docs/policies/v1/domain/member.md "회원 탈퇴").
 *
 * <p>진행 중인 리그에서 탈퇴자의 현금과 모든 종목의 보유 주식을 소멸시킨다. 이후 거래는
 * {@link AssetTradeService}가 거절한다. 종료된 리그는 확정된 결과를 유지하므로 대상이 아니고,
 * 종료 시각이 지난 리그에서는 자산을 유지한 채 거래만 막는다.
 *
 * <p>회원 탈퇴 UseCase가 리그 락을 잡은 뒤 호출한다. 락이 탈퇴 트랜잭션이 끝날 때까지 체결을 막는다.
 */
@Service
@RequiredArgsConstructor
public class AssetWithdrawalService {

    private final AccountRepository accountRepository;
    private final HoldingRepository holdingRepository;
    private final LeagueQueryService leagueQueryService;

    /**
     * 참여자의 현금과 보유 주식을 소멸시키고 탈퇴 처리한다. 자산이 배분되지 않았으면(계좌 없음) 아무것도 하지
     * 않는다.
     *
     * @param leagueId 리그 ID
     * @param playerId 탈퇴한 회원의 플레이어 ID
     */
    @Transactional
    public void discardAssets(long leagueId, long playerId) {
        // 락 순서는 체결 정산과 같은 "계좌 → 보유 주식"이다. 계좌 락이 정산과 소멸을 직렬화한다.
        accountRepository.findWithLockByLeagueIdAndPlayerId(leagueId, playerId)
                .ifPresent(account -> {
                    account.discardForWithdrawal();
                    holdingRepository.findAllByLeagueIdAndPlayerId(leagueId, playerId)
                            .forEach(Holding::discardForWithdrawal);
                });
    }

    /**
     * 회원이 참여 중인 진행 중 리그 전체에서 현금과 보유 주식을 소멸시킨다. 회원이 삭제되기 전 탈퇴
     * 트랜잭션 안에서 호출한다.
     *
     * <p>종료 시각이 지났지만 아직 종료 처리되지 않은 리그에서는 자산을 유지하고 거래만 막는다. 종료 후 탈퇴라
     * 최종 결과에 남기 때문이다.
     *
     * @param memberId 탈퇴한 회원 ID
     * @param withdrawnAt 플레이어에 기록한 탈퇴 일시. 결과 산정도 이 시각으로 종료 전 탈퇴인지 판정한다
     */
    @Transactional
    public void discardAssetsOfMember(long memberId, LocalDateTime withdrawnAt) {
        for (MemberPlayer player : leagueQueryService.findStartedPlayersOfMember(memberId)) {
            if (leagueQueryService.isEndDue(player.leagueId(), withdrawnAt)) {
                accountRepository
                        .findWithLockByLeagueIdAndPlayerId(player.leagueId(), player.playerId())
                        .ifPresent(Account::closeForWithdrawal);
            } else {
                discardAssets(player.leagueId(), player.playerId());
            }
        }
    }
}
