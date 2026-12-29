package kr.ject.naspi.admin.league;

import java.util.Map;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.CreatedLeague;
import kr.ject.naspi.league.application.LeagueCreationUseCase;
import kr.ject.naspi.league.application.LeagueService;
import kr.ject.naspi.league.application.LeagueStartUseCase;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.market.application.StockListingService;
import kr.ject.naspi.member.application.MemberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 선택한 회원들로 리그를 만드는 개발계 테스트 기능.
 *
 * <p>리그 생성, 초대 코드 입장, 상장, 시작을 실제 서비스로 차례로 호출하므로 인원·동시 참여 수·종목 이름 등의
 * 정책 제한이 그대로 적용된다.
 */
@Slf4j
@Component
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
class AdminLeagueCreator {

    private final MemberService memberService;
    private final LeagueCreationUseCase leagueCreationUseCase;
    private final LeagueService leagueService;
    private final StockListingService stockListingService;
    private final LeagueStartUseCase leagueStartUseCase;

    /**
     * 리그를 만들고 선택한 회원을 모두 상장시킨다. 한 명이라도 실패하면 전체가 롤백된다.
     *
     * @param form 리그 이름, 방장, 회원별 종목, 바로 시작 여부
     * @return 생성된 리그 ID
     * @throws NaspiBizException 방장을 고르지 않았거나, 시작할 인원이 부족하거나, 정책 제한에 걸린 경우
     */
    @Transactional
    public long create(LeagueCreationForm form) {
        Map<Long, LeagueCreationForm.StockInput> stocks = form.stocks();
        if (form.hostId() == null || !stocks.containsKey(form.hostId())) {
            throw new NaspiBizException(ErrorCode.INVALID_REQUEST,
                    "선택한 회원 중에서 방장을 골라 주세요.");
        }
        if (form.start() && stocks.size() < League.MIN_PARTICIPANTS_TO_START) {
            throw new NaspiBizException(ErrorCode.LEAGUE_NOT_STARTABLE,
                    "바로 시작하려면 회원을 " + League.MIN_PARTICIPANTS_TO_START
                            + "명 이상 선택해야 합니다.");
        }

        CreatedLeague league = createByHost(form);
        stocks.forEach((memberId, stock) -> {
            if (!memberId.equals(form.hostId())) {
                joinAndList(league, memberId, stock);
            }
        });
        if (form.start()) {
            leagueStartUseCase.start(form.hostId(), league.leagueId());
        }
        log.info("어드민에서 리그를 생성했습니다. leagueId={}, members={}, started={}",
                league.leagueId(), stocks.size(), form.start());
        return league.leagueId();
    }

    private CreatedLeague createByHost(LeagueCreationForm form) {
        LeagueCreationForm.StockInput stock = form.stocks().get(form.hostId());
        String hostName = memberService.getName(form.hostId());
        try {
            return leagueCreationUseCase.create(form.hostId(), form.leagueName(), stock.name(),
                    stock.description());
        } catch (NaspiBizException e) {
            throw e.getErrorCode() == ErrorCode.INVALID_LEAGUE_NAME
                    ? e : withMember(e, form.hostId(), hostName);
        }
    }

    private void joinAndList(CreatedLeague league, long memberId,
                             LeagueCreationForm.StockInput stock) {
        String memberName = memberService.getName(memberId);
        try {
            leagueService.join(memberId, league.inviteCode());
            stockListingService.list(league.leagueId(), memberId, stock.name(),
                    stock.description());
        } catch (NaspiBizException e) {
            throw withMember(e, memberId, memberName);
        }
    }

    /** 어느 회원 때문에 실패했는지 화면에서 알 수 있게 메시지 앞에 회원을 붙인다. */
    private static NaspiBizException withMember(NaspiBizException e, long memberId, String name) {
        return new NaspiBizException(e.getErrorCode(),
                name + " (#" + memberId + "): " + e.getMessage());
    }
}
