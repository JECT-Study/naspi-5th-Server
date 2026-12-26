package kr.ject.naspi.league.api.result;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.common.security.SecurityConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueResultQueryUseCase;
import kr.ject.naspi.league.application.LeagueResultView;
import kr.ject.naspi.league.application.LeagueResultView.DailyAsset;
import kr.ject.naspi.league.application.LeagueResultView.ListedStock;
import kr.ject.naspi.league.application.LeagueResultView.ResultHolding;
import kr.ject.naspi.league.application.LeagueResultView.ResultPlayer;
import kr.ject.naspi.league.application.LeagueResultView.ResultStock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@ActiveProfiles("test")
@WebMvcTest(LeagueResultController.class)
@Import(SecurityConfig.class)
class LeagueResultControllerTest {

    private static final long MEMBER_ID = 7L;
    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 16, 15, 0);
    private static final LocalDateTime ENDS_AT = LocalDateTime.of(2026, 11, 23, 9, 0);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LeagueResultQueryUseCase leagueResultQueryUseCase;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("참여자는 종료된 리그의 최종 순위와 참여자별 현금, 종목별 보유 수량·평가액, 총자산, 손익, 수익률과 "
            + "본인의 거래일별 자산 추이를 조회할 수 있다")
    void getResult() throws Exception {
        given(leagueResultQueryUseCase.getResult(MEMBER_ID, 3L)).willReturn(new LeagueResultView(
                3L, "우리 리그", STARTED_AT, ENDS_AT,
                List.of(new ResultStock(11L, "나스피", 10_400L),
                        new ResultStock(12L, "손님전자", 9_000L)),
                List.of(new ResultPlayer(9L, 1, "방장", false, 126_000_000L, 100_000_000L,
                                26_000_000L, new BigDecimal("26.0"),
                                new ListedStock(11L, "나스피"),
                                List.of(new ResultHolding(11L, "나스피", 3, 2_500L,
                                        26_000_000L))),
                        new ResultPlayer(10L, 2, "탈퇴한 사용자", true, 90_000_000L,
                                90_000_000L, -10_000_000L, new BigDecimal("-10.0"),
                                new ListedStock(12L, "손님전자"), List.of())),
                List.of(new DailyAsset(1, 95_000_000L, 0L, 95_000_000L),
                        new DailyAsset(7, 90_000_000L, 0L, 90_000_000L))));

        mockMvc.perform(get("/api/leagues/3/result").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.leagueId").value(3))
                .andExpect(jsonPath("$.data.name").value("우리 리그"))
                .andExpect(jsonPath("$.data.startedAt").value("2026-11-16T15:00:00"))
                .andExpect(jsonPath("$.data.endsAt").value("2026-11-23T09:00:00"))
                .andExpect(jsonPath("$.data.stocks[0].stockId").value(11))
                .andExpect(jsonPath("$.data.stocks[0].name").value("나스피"))
                .andExpect(jsonPath("$.data.stocks[0].finalEvaluationPrice").value(10_400))
                .andExpect(jsonPath("$.data.stocks[0].stockColor").doesNotExist())
                .andExpect(jsonPath("$.data.players[0].playerId").value(9))
                .andExpect(jsonPath("$.data.players[0].rank").value(1))
                .andExpect(jsonPath("$.data.players[0].name").value("방장"))
                .andExpect(jsonPath("$.data.players[0].me").value(false))
                .andExpect(jsonPath("$.data.players[0].totalAsset").value(126_000_000))
                .andExpect(jsonPath("$.data.players[0].cash").value(100_000_000))
                .andExpect(jsonPath("$.data.players[0].profit").value(26_000_000))
                .andExpect(jsonPath("$.data.players[0].returnRate").value(26.0))
                .andExpect(jsonPath("$.data.players[0].stock.stockId").value(11))
                .andExpect(jsonPath("$.data.players[0].stock.name").value("나스피"))
                .andExpect(jsonPath("$.data.players[0].stock.stockColor").doesNotExist())
                .andExpect(jsonPath("$.data.players[0].holdings[0].stockId").value(11))
                .andExpect(jsonPath("$.data.players[0].holdings[0].stockName").value("나스피"))
                .andExpect(jsonPath("$.data.players[0].holdings[0].stockColor").value(3))
                .andExpect(jsonPath("$.data.players[0].holdings[0].quantity").value(2_500))
                .andExpect(jsonPath("$.data.players[0].holdings[0].valuation").value(26_000_000))
                .andExpect(jsonPath("$.data.players[1].name").value("탈퇴한 사용자"))
                .andExpect(jsonPath("$.data.players[1].me").value(true))
                .andExpect(jsonPath("$.data.players[1].profit").value(-10_000_000))
                .andExpect(jsonPath("$.data.players[1].returnRate").value(-10.0))
                .andExpect(jsonPath("$.data.players[1].holdings").isEmpty())
                .andExpect(jsonPath("$.data.myDailyAssets[0].tradingDay").value(1))
                .andExpect(jsonPath("$.data.myDailyAssets[0].cash").value(95_000_000))
                .andExpect(jsonPath("$.data.myDailyAssets[0].stockValuation").value(0))
                .andExpect(jsonPath("$.data.myDailyAssets[0].totalAsset").value(95_000_000))
                .andExpect(jsonPath("$.data.myDailyAssets[1].tradingDay").value(7));
    }

    @Test
    @DisplayName("종료 시각 전인 리그의 결과를 조회하면 아직 종료되지 않은 리그 코드로 응답한다")
    void notEnded() throws Exception {
        given(leagueResultQueryUseCase.getResult(MEMBER_ID, 3L))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_NOT_ENDED));

        mockMvc.perform(get("/api/leagues/3/result").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("214"));
    }

    @Test
    @DisplayName("종료 시각이 지났지만 종료 처리 전이면 결과 집계 중 코드로 응답한다")
    void calculating() throws Exception {
        given(leagueResultQueryUseCase.getResult(MEMBER_ID, 3L))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_RESULT_CALCULATING));

        mockMvc.perform(get("/api/leagues/3/result").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("215"));
    }

    @Test
    @DisplayName("로그인하지 않으면 리그 결과를 조회할 수 없다")
    void unauthenticated() throws Exception {
        mockMvc.perform(get("/api/leagues/3/result"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));

        then(leagueResultQueryUseCase).should(never()).getResult(anyLong(), anyLong());
    }

    private static RequestPostProcessor loginMember() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new LoginMember(MEMBER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
