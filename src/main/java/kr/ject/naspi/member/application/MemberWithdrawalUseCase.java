package kr.ject.naspi.member.application;

import java.time.LocalDateTime;
import kr.ject.naspi.asset.application.AssetWithdrawalService;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueLeaveUseCase;
import kr.ject.naspi.league.application.LeagueService;
import kr.ject.naspi.league.application.LeagueTradingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴.
 *
 * <p>정책 (docs/policies/v1/domain/member.md "회원 탈퇴"): 즉시 탈퇴하고 회원 정보를 hard delete 한다.
 * 대기실에서는 퇴장 처리하고, 시작된 리그에서는 플레이어를 남긴 채 탈퇴 일시를 기록한다. 진행 중인 리그에서는
 * 현금과 보유 주식을 소멸시킨다.
 *
 * <p>탈퇴 후속 처리는 하위 모듈이 맡으므로 UseCase로 만들어 각 모듈의 application을 직접 호출한다.
 * 한 트랜잭션에서 처리해 후속 처리가 실패하면 탈퇴도 롤백된다.
 */
@Service
@RequiredArgsConstructor
public class MemberWithdrawalUseCase {

    private final MemberService memberService;
    private final LeagueLeaveUseCase leagueLeaveUseCase;
    private final LeagueService leagueService;
    private final LeagueTradingService leagueTradingService;
    private final AssetWithdrawalService assetWithdrawalService;

    /**
     * 회원을 즉시 탈퇴시킨다.
     *
     * @param memberId 회원 ID
     * @throws NaspiBizException 회원이 없는 경우
     */
    @Transactional
    public void withdraw(long memberId) {
        // 이미 탈퇴한 회원이면 후속 처리 전에 거절한다 (남아 있는 플레이어에 탈퇴 일시를 다시 기록하지 않는다).
        memberService.getName(memberId);
        // 대기실 퇴장이 자산 소멸보다 먼저다. 퇴장은 대기실을 잠근 뒤 상태를 다시 확인하므로, 동시에
        // 시작 중인 대기실은 시작 커밋을 기다린다. 그래야 뒤의 진행 중 리그 조회가 방금 시작된 리그를 놓치지 않는다
        // (먼저 조회하면 대기실로 보여 빠지고, 탈퇴 일시만 기록되어 자산이 소멸되지 않는다).
        leagueLeaveUseCase.leaveAllWaitingRooms(memberId);
        // 진행 중인 리그를 모두 잠가 체결·거래일 전환·리그 종료와 겹치지 않게 한다. 락은 이 트랜잭션이 끝날 때까지
        // 유지된다. 락 순서가 체결과 같은 "리그 → 계좌"가 되도록 탈퇴 일시 기록과 자산 소멸보다 먼저 잡는다.
        leagueTradingService.lockStartedLeaguesOfMember(memberId);
        // 기록한 탈퇴 일시로 자산 소멸 여부를 정한다. 결과 산정과 같은 시각을 써야 종료 시각 경계에서 어긋나지 않는다.
        LocalDateTime withdrawnAt = leagueService.recordWithdrawal(memberId);
        assetWithdrawalService.discardAssetsOfMember(memberId, withdrawnAt);
        memberService.withdraw(memberId);
    }
}
