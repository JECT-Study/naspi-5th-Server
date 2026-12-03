package kr.ject.naspi.league.api.result;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueResultQueryUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 종료된 리그의 최종 결과 조회 (LEA-14).
 */
@Tag(name = "리그", description = "리그 생성, 초대 코드로 대기실 입장, 리그 조회")
@RestController
@RequiredArgsConstructor
public class LeagueResultController {

    private final LeagueResultQueryUseCase leagueResultQueryUseCase;

    /**
     * 종료된 리그의 최종 순위와 참여자별 자산 내역, 본인의 거래일별 자산 추이를 조회한다.
     *
     * @param loginMember 로그인한 회원
     * @param leagueId 리그 ID
     * @return 리그 최종 결과
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나, 리그가 없거나, 아직 결과가 확정되지 않은 경우
     */
    @Operation(
            summary = "리그 결과 조회",
            description = """
                    종료된 리그의 최종 순위와 참여자별 현금, 종목별 보유 수량·평가액, 총자산, 손익, \
                    수익률과 본인의 거래일별 자산 추이를 조회한다. 리그 참여자만 조회할 수 있다. \
                    결과는 영구 보관되며, 종료 후 탈퇴한 참여자도 확정 결과가 그대로 유지된다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.

                    **성공 시** HTTP 200, `code` `"000"`, `data`에 다음 값.
                    - `name`: 리그 이름
                    - `startedAt`·`endsAt`: 리그 시작·종료 일시 (KST)
                    - `stocks`: 리그 종목 목록 (종목 ID 순)
                      - `stockId`, `name`: 종목 ID와 이름
                      - `finalEvaluationPrice`: 종료 평가 가격 (1주당 원, 마지막 거래일 VWAP)
                    - `players`: 최종 순위 순 목록. 총자산이 같으면 공동 순위(같은 `rank`)이고 \
                    상장 일시가 이른 참여자가 먼저 온다
                      - `rank`: 최종 순위 (1부터)
                      - `name`: 표시 이름. 종료 후 탈퇴한 참여자면 `"탈퇴한 사용자"`
                      - `me`: 조회한 회원 본인 여부 (목록에서 정확히 1명)
                      - `totalAsset`·`cash`: 최종 총자산·현금 (원)
                      - `profit`: 최종 손익 (원, 최종 총자산 − 1억 원)
                      - `returnRate`: 최종 수익률 (%, 소수 첫째 자리)
                      - `stock`: 참여자가 상장한 종목 (`stockId`, `name`). \
                    보유 종목의 자사주 여부는 이 `stockId`와 비교해 판단한다
                      - `holdings`: 종목별 보유 (`stockId`, `stockName`, \
                    `stockColor`(종목 프로필 색 번호 1~10, 색 배정 전 기존 종목이면 `null`), `quantity` 주, \
                    `valuation` 원 = 수량 × 종료 평가 가격). 보유 수량이 있는 종목만, 종목 ID 순
                    - `myDailyAssets`: 본인의 거래일별 자산 추이 (거래일 오름차순). \
                    `tradingDay`(1~7), `cash`, `stockValuation`(보유 주식 평가금액, 그 거래일 종가 기준. \
                    마지막 거래일은 종료 평가 가격 기준), `totalAsset`. \
                    마지막 거래일 값은 `players`의 본인 최종 총자산과 같다

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 200 | `"004"` | 리그에 입장하지 않은 회원 (없는 리그 포함) | 메시지 표시 |
                    | 200 | `"204"` | 만료·삭제된 대기실 | 메시지 표시 |
                    | 200 | `"214"` | 아직 종료 시각 전인 리그 (대기실 포함) | 메시지 표시 |
                    | 200 | `"215"` | 종료 시각이 지났지만 결과 집계 중 | 계산 중 안내 후 잠시 뒤 다시 조회 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @GetMapping("/api/leagues/{leagueId}/result")
    public Result<LeagueResultResponse> getResult(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember,
            @PathVariable long leagueId) {
        return Result.success(LeagueResultResponse.from(
                leagueResultQueryUseCase.getResult(loginMember.memberId(), leagueId)));
    }
}
