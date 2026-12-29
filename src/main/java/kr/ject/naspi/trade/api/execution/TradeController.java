package kr.ject.naspi.trade.api.execution;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.trade.application.TradeService;
import kr.ject.naspi.trade.domain.Trade;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 현재가 매수·매도 (ORD-02).
 */
@Tag(name = "매매", description = "현재가 매수·매도와 체결 내역")
@RestController
@RequiredArgsConstructor
class TradeController {

    private final TradeService tradeService;

    /**
     * 로그인 회원이 종목을 현재가로 매수하거나 매도한다.
     *
     * @param loginMember 로그인한 회원
     * @param leagueId 리그 ID
     * @param request 매수·매도 요청
     * @return 체결 결과
     * @throws NaspiBizException 요청이 잘못되었거나 체결이 거절되는 경우
     */
    @Operation(
            summary = "현재가 매수·매도",
            description = """
                    로그인 회원이 종목을 현재가로 매수하거나 매도한다. 전량 즉시 체결되므로 성공 응답은 곧 전량 \
                    체결이다. 주문하는 플레이어는 로그인 회원 본인으로 서버가 정한다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.
                    - `stockId`: 종목 ID, `side`: `BUY` 또는 `SELL`, `quantity`: 1주 이상
                    - `requestId`: 중복 요청 방지용 ID (1~64자). 주문 화면을 열 때 만들고, 체결에 성공하면 새로 \
                    만든다. 같은 값이 다시 오면 새로 체결하지 않고 처음 체결 결과를 응답한다
                    - 가격은 받지 않는다. 서버가 처리하는 시점의 현재가로 체결되므로 화면에 보이던 가격과 다를 수 \
                    있다. 실제 체결 결과는 응답의 `price`, `amount`로 표시한다

                    **성공 시** HTTP 200, `code` `"000"`, `data`에 다음 값.
                    - `tradeId`: 체결 ID, `stockId`: 종목 ID, `side`: 매매 구분
                    - `price`: 체결가, `quantity`: 체결 수량, `amount`: 체결 금액
                    - `executedAt`: 체결 일시 (KST)

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 200 | `"001"` | 매매 구분 누락, `requestId` 누락 또는 64자 초과 | 요청 값 수정 |
                    | 200 | `"004"` | 리그에 입장하지 않은 회원 | 메시지 표시 |
                    | 200 | `"204"` | 리그를 찾을 수 없음 (만료·삭제된 대기실 포함) | 메시지 표시 |
                    | 200 | `"211"` | 아직 시작하지 않은 리그 | 메시지 표시 |
                    | 200 | `"212"` | 이미 종료된 리그 | 메시지 표시 |
                    | 200 | `"213"` | 09:00 거래일 전환 처리에 실패함 (일시적 서버 오류) | 잠시 후 재시도 |
                    | 200 | `"304"` | 리그에 없는 종목 | 메시지 표시 |
                    | 200 | `"401"` | 현금 부족 (매수) | 메시지 표시 |
                    | 200 | `"402"` | 보유 수량 부족 (매도) | 메시지 표시 |
                    | 200 | `"404"` | 탈퇴한 참여자 | 메시지 표시 |
                    | 200 | `"501"` | 수량이 1주 미만 | 다시 입력 |
                    | 400 | `"002"` | 요청 본문 누락·형식 오류 (`side` 값이 올바르지 않은 경우 포함) | 요청 값 수정 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @PostMapping("/api/leagues/{leagueId}/trades")
    public Result<TradeResponse> trade(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember,
            @PathVariable long leagueId,
            @RequestBody TradeRequest request) {
        if (request.side() == null || !isValidRequestId(request.requestId())) {
            throw new NaspiBizException(ErrorCode.INVALID_REQUEST);
        }
        return Result.success(TradeResponse.from(tradeService.trade(loginMember.memberId(),
                leagueId, request.stockId(), request.side(), request.quantity(),
                request.requestId())));
    }

    private static boolean isValidRequestId(String requestId) {
        return requestId != null && !requestId.isBlank()
                && requestId.length() <= Trade.MAX_REQUEST_ID_LENGTH;
    }
}
