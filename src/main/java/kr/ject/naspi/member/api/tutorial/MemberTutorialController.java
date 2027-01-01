package kr.ject.naspi.member.api.tutorial;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.member.application.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인한 회원의 튜토리얼 완료 처리.
 */
@Tag(name = "튜토리얼", description = "로그인한 회원의 튜토리얼 완료 처리")
@RestController
@RequestMapping("/api/members/me/tutorial")
@RequiredArgsConstructor
public class MemberTutorialController {

    private final MemberService memberService;

    /**
     * 로그인한 회원의 튜토리얼을 완료 상태로 바꾼다.
     *
     * @param loginMember 로그인한 회원
     * @return 성공 응답
     * @throws NaspiBizException 회원 정보가 없는 경우
     */
    @Operation(
            summary = "튜토리얼 완료",
            description = """
                    로그인한 회원의 튜토리얼을 완료 상태로 바꾼다. 완료 여부는 회원별로 저장된다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.
                    - 본문은 없다.

                    **성공 시** HTTP 200, `code` `"000"`. 이미 완료한 회원이 다시 호출해도 성공으로 응답한다.

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 200 | `"103"` | 회원 정보 없음 (탈퇴 등) | 카카오 로그인부터 다시 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @PostMapping("/complete")
    public Result<Void> complete(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember) {
        memberService.completeTutorial(loginMember.memberId());
        return Result.success();
    }
}
