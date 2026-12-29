package kr.ject.naspi.league.api.ranking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.DailyRankingQueryUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 진행 중인 리그의 일일 랭킹 조회 (LEA-19).
 */
@Tag(name = "리그", description = "리그 생성, 초대 코드로 대기실 입장, 리그 조회")
@RestController
@RequiredArgsConstructor
public class DailyRankingController {

    private final DailyRankingQueryUseCase dailyRankingQueryUseCase;

    /**
     * 직전 거래일 종료 시점 총자산 기준의 일일 랭킹을 조회한다.
     *
     * @param loginMember 로그인한 회원
     * @param leagueId 리그 ID
     * @return 일일 랭킹
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나, 리그가 없거나, 종료 시각이 지난 경우
     */
    @Operation(
            summary = "일일 랭킹 조회",
            description = """
                    진행 중인 리그의 직전 거래일 종료 시점 총자산 기준 순위를 조회한다. 리그 참여자만 \
                    조회할 수 있다. 첫 거래일 종료 후 다음 거래일 09:00 KST에 처음 공개되고, \
                    매 거래일 09:00 KST에 직전 거래일 집계로 갱신된다. 09:00 이후 새 집계가 끝나기 \
                    전까지는 이전 순위(마감된 최신 거래일 기준)를 유지하고, 집계가 끝나면 갱신된다. \
                    순위 산정 전에 탈퇴한 참여자는 제외한다. 산정 뒤에 탈퇴한 참여자는 다음 갱신까지 순위를 \
                    유지하고 이름만 `"탈퇴한 사용자"`로 바뀐다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.

                    **성공 시** HTTP 200, `code` `"000"`, `data`에 다음 값.
                    - `published`: 순위 공개 여부. 첫 순위 공개 전(대기실, 1일차, 2일차 09:00 이후 \
                    1일차 집계 전)이면 `false`이고 \
                    `tradingDay`·`tradingDate`는 `null`, `players`는 빈 목록이다
                    - `tradingDay`: 기준 거래일 번호 (직전 거래일. 새 집계 전이면 마감된 최신 거래일)
                    - `tradingDate`: 기준 거래일자 (`yyyy-MM-dd`, KST)
                    - `players`: 순위 순 목록. 총자산이 같으면 공동 순위(같은 `rank`)이고 \
                    상장 일시가 이른 참여자가 먼저 온다
                      - `rank`: 순위 (1부터). 공동 순위 다음 순위는 동점자 수만큼 건너뛴다 (1, 1, 3)
                      - `playerId`: 플레이어 ID
                      - `name`: 표시 이름
                      - `stockName`: 참여자가 상장한 종목 이름
                      - `totalAsset`: 기준 거래일 종료 시점 총자산 (원)
                      - `returnRate`: 총자산 수익률 (%, 소수 첫째 자리)
                      - `me`: 조회한 회원 본인 여부

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 200 | `"004"` | 리그에 입장하지 않은 회원 (없는 리그 포함) | 메시지 표시 |
                    | 200 | `"204"` | 만료·삭제된 대기실 | 메시지 표시 |
                    | 200 | `"212"` | 종료된 리그 | 리그 결과 페이지로 이동 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @GetMapping("/api/leagues/{leagueId}/daily-ranking")
    public Result<DailyRankingResponse> getDailyRanking(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember,
            @PathVariable long leagueId) {
        return Result.success(DailyRankingResponse.from(
                dailyRankingQueryUseCase.getDailyRanking(loginMember.memberId(), leagueId)));
    }
}
