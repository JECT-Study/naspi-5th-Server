package kr.ject.naspi.trade.api.candle;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import kr.ject.naspi.common.response.Result;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.trade.application.CandleInterval;
import kr.ject.naspi.trade.application.CandleQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 과거 캔들 조회 (WS-06).
 */
@Tag(name = "매매")
@RestController
@RequiredArgsConstructor
class CandleController {

    private final CandleQueryService candleQueryService;

    /**
     * 로그인 회원이 리그 종목의 리그 시작부터 지금까지의 캔들을 조회한다.
     *
     * @param loginMember 로그인한 회원
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param interval 봉 단위
     * @return 오래된 순 캔들
     * @throws NaspiBizException 조회가 거절되는 경우
     */
    @Operation(
            summary = "과거 캔들 조회",
            description = """
                    리그 참여자가 종목 차트의 캔들(시가·고가·저가·종가·거래량)을 조회한다. \
                    리그 시작부터 지금까지의 봉을 오래된 순으로 주며 진행 중인 봉을 포함한다. \
                    이후 봉은 웹소켓 `/topic/leagues/{leagueId}/stocks/{stockId}/candles`로 이어 그린다.

                    **요청**
                    - 로그인 세션 쿠키가 필요하다. \
                    `credentials: 'include'`(axios: `withCredentials: true`)로 호출한다.
                    - `interval`: 봉 단위. `MINUTE_10`(10분봉), `HOUR_1`(1시간봉), `DAY_1`(1일봉)

                    **봉 규칙**
                    - 10분봉·1시간봉은 KST 시계 기준으로 자른다 (10분봉 xx:00, xx:10 …, 1시간봉 xx:00). \
                    리그 시작 일시가 경계가 아니면 첫 봉 `startedAt`은 시작 일시가 속한 봉의 경계이고, \
                    리그 시작 이후의 현재가 변동과 체결만 집계한다
                    - 1일봉 1개는 거래일 1일이다. `startedAt`은 거래일 시작 일시(1일차는 리그 시작 일시, \
                    이후는 09:00)이고, 1일차는 리그 시작 일시부터 다음 날 09:00 전까지 봉 1개다
                    - 시·고·저·종가는 뉴스로 바뀐 현재가 기준이다. 매매는 가격을 바꾸지 않는다
                    - 현재가 변동이 없는 봉은 직전 봉 종가(첫 봉은 시초가 100,000원)로 시·고·저·종가를 \
                    채우고, 체결이 없는 봉은 거래량이 0이다

                    **성공 시** HTTP 200, `code` `"000"`, `data`는 봉 배열. 각 봉은 웹소켓 캔들 토픽의 \
                    `Candle`과 같은 필드다.
                    - `startedAt`: 봉 시작 시각 (KST, 예 `2026-11-09T14:20:00`)
                    - `openPrice`: 시가(원). 봉 시작 시점의 현재가 (직전 봉 종가와 같다)
                    - `highPrice`, `lowPrice`: 고가·저가(원)
                    - `closePrice`: 종가(원). 봉이 끝날 때의 현재가. 1일봉은 그 거래일의 종가
                    - `volume`: 거래량(주). 체결 수량 합
                    - 시작 전 리그(대기실)는 거래일이 없으므로 빈 배열

                    **실패 응답** (`code`는 3자리 문자열)

                    | HTTP | code | 상황 | 프론트 처리 |
                    |---|---|---|---|
                    | 400 | `"002"` | `interval`이 없거나 `MINUTE_10`·`HOUR_1`·`DAY_1`이 아님 | 요청 값 확인 |
                    | 200 | `"004"` | 리그에 입장하지 않은 회원 | 메시지 표시 |
                    | 200 | `"204"` | 리그를 찾을 수 없음 (만료·삭제된 대기실 포함) | 메시지 표시 |
                    | 200 | `"212"` | 이미 종료된 리그 | 메시지 표시 |
                    | 200 | `"304"` | 리그에 없는 `stockId` | 메시지 표시 |
                    | 401 | `"003"` | 로그인하지 않음 (세션 만료) | 카카오 로그인부터 다시 |
                    """)
    @GetMapping("/api/leagues/{leagueId}/stocks/{stockId}/candles")
    public Result<List<CandleResponse>> getCandles(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginMember loginMember,
            @PathVariable long leagueId,
            @PathVariable long stockId,
            @Parameter(description = "봉 단위. MINUTE_10: 10분봉, HOUR_1: 1시간봉, DAY_1: 1일봉(거래일 1일)",
                    required = true)
            @RequestParam CandleInterval interval) {
        return Result.success(candleQueryService.getCandles(loginMember.memberId(), leagueId,
                        stockId, interval).stream()
                .map(CandleResponse::from)
                .toList());
    }
}
