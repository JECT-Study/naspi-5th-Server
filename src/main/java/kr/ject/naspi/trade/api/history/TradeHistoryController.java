package kr.ject.naspi.trade.api.history;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.trade.application.TradeHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 체결 내역 조회 (ORD-13).
 */
@Tag(name = "매매")
@RestController
@RequiredArgsConstructor
class TradeHistoryController {

    private final TradeHistoryService tradeHistoryService;

    /**
     * 로그인 회원 본인의 체결 내역을 조회한다.
     *
     * @param loginMember 로그인한 회원
     * @param leagueId 리그 ID
     * @param stockId 종목 ID. 생략하면 전체 종목
     * @return 체결 내역
     * @throws NaspiBizException 조회가 거절되는 경우
     */
    @Operation(
            summary = "체결 내역 조회",
            description = """
                    로그인 회원이 진행 중인 리그에서 본인의 체결 내역을 최신순으로 조회한다. 페이지네이션은 없다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.
                    - `stockId`(선택): 생략하면 전체 종목, 지정하면 해당 종목 체결만

                    **성공 시** HTTP 200, `code` `"000"`, `data.trades`에 체결 배열 (없으면 빈 배열). \
                    각 체결은 다음 값.
                    - `tradeId`, `stockId`, `stockName`: 체결·종목 정보
                    - `stockColor`: 종목 프로필 색 번호(1~10), 색 배정 전 기존 종목이면 `null`
                    - `side`: `BUY`(매수) / `SELL`(매도)
                    - `price`: 체결가, `quantity`: 체결 수량, `executedAt`: 체결 일시 (KST)

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 400 | `"002"` | `stockId` 형식 오류 | 요청 값 수정 |
                    | 200 | `"004"` | 리그에 입장하지 않은 회원 | 메시지 표시 |
                    | 200 | `"204"` | 리그를 찾을 수 없음 (만료·삭제된 대기실 포함) | 메시지 표시 |
                    | 200 | `"211"` | 아직 시작하지 않은 리그 | 메시지 표시 |
                    | 200 | `"212"` | 이미 종료된 리그 | 메시지 표시 |
                    | 200 | `"304"` | 리그에 없는 `stockId` | 메시지 표시 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @GetMapping("/api/leagues/{leagueId}/trades")
    public Result<TradeHistoryResponse> findMine(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember,
            @PathVariable long leagueId,
            @RequestParam(required = false) Long stockId) {
        return Result.success(TradeHistoryResponse.from(
                tradeHistoryService.findMine(loginMember.memberId(), leagueId, stockId)));
    }
}
