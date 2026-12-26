package kr.ject.naspi.league.api.ranking;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.common.security.SecurityConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.DailyRankingQueryUseCase;
import kr.ject.naspi.league.application.DailyRankingView;
import kr.ject.naspi.league.application.DailyRankingView.RankedPlayer;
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
@WebMvcTest(DailyRankingController.class)
@Import(SecurityConfig.class)
class DailyRankingControllerTest {

    private static final long MEMBER_ID = 7L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DailyRankingQueryUseCase dailyRankingQueryUseCase;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("참여자는 직전 거래일 기준 순위, 이름, 종목 이름, 총자산, 수익률을 조회할 수 있다")
    void getDailyRanking() throws Exception {
        given(dailyRankingQueryUseCase.getDailyRanking(MEMBER_ID, 3L)).willReturn(
                new DailyRankingView(3L, true, 2, LocalDate.of(2026, 11, 17), List.of(
                        new RankedPlayer(9L, 1, "김수빈", "수빈전자", 115_240_000L,
                                new BigDecimal("15.2"), false),
                        new RankedPlayer(10L, 1, "이세영", "세영바이오", 115_240_000L,
                                new BigDecimal("15.2"), true),
                        new RankedPlayer(11L, 3, "김진영", "진영케미칼", 98_800_000L,
                                new BigDecimal("-1.2"), false))));

        mockMvc.perform(get("/api/leagues/3/daily-ranking").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.leagueId").value(3))
                .andExpect(jsonPath("$.data.published").value(true))
                .andExpect(jsonPath("$.data.tradingDay").value(2))
                .andExpect(jsonPath("$.data.tradingDate").value("2026-11-17"))
                .andExpect(jsonPath("$.data.players[0].rank").value(1))
                .andExpect(jsonPath("$.data.players[0].playerId").value(9))
                .andExpect(jsonPath("$.data.players[0].name").value("김수빈"))
                .andExpect(jsonPath("$.data.players[0].stockName").value("수빈전자"))
                .andExpect(jsonPath("$.data.players[0].totalAsset").value(115_240_000))
                .andExpect(jsonPath("$.data.players[0].returnRate").value(15.2))
                .andExpect(jsonPath("$.data.players[0].me").value(false))
                .andExpect(jsonPath("$.data.players[0].profit").doesNotExist())
                .andExpect(jsonPath("$.data.players[0].stockId").doesNotExist())
                .andExpect(jsonPath("$.data.players[0].stockColor").doesNotExist())
                .andExpect(jsonPath("$.data.players[1].rank").value(1))
                .andExpect(jsonPath("$.data.players[1].me").value(true))
                .andExpect(jsonPath("$.data.players[2].rank").value(3))
                .andExpect(jsonPath("$.data.players[2].returnRate").value(-1.2));
    }

    @Test
    @DisplayName("첫 순위 공개 전에는 공개 여부 false와 빈 목록으로 응답한다")
    void notPublished() throws Exception {
        given(dailyRankingQueryUseCase.getDailyRanking(MEMBER_ID, 3L)).willReturn(
                new DailyRankingView(3L, false, null, null, List.of()));

        mockMvc.perform(get("/api/leagues/3/daily-ranking").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.published").value(false))
                .andExpect(jsonPath("$.data.tradingDay").doesNotExist())
                .andExpect(jsonPath("$.data.tradingDate").doesNotExist())
                .andExpect(jsonPath("$.data.players").isEmpty());
    }

    @Test
    @DisplayName("오전 9시 이후 새 집계가 끝나기 전까지는 이전 순위를 유지하고, 응답의 기준 거래일로 구분한다")
    void keepsPreviousRanking() throws Exception {
        given(dailyRankingQueryUseCase.getDailyRanking(MEMBER_ID, 3L)).willReturn(
                new DailyRankingView(3L, true, 1, LocalDate.of(2026, 11, 16), List.of(
                        new RankedPlayer(9L, 1, "김수빈", "수빈전자", 101_000_000L,
                                new BigDecimal("1.0"), true))));

        mockMvc.perform(get("/api/leagues/3/daily-ranking").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.published").value(true))
                .andExpect(jsonPath("$.data.tradingDay").value(1))
                .andExpect(jsonPath("$.data.tradingDate").value("2026-11-16"))
                .andExpect(jsonPath("$.data.players[0].rank").value(1));
    }

    @Test
    @DisplayName("리그 종료 시각부터는 이미 종료된 리그 코드로 응답한다")
    void ended() throws Exception {
        given(dailyRankingQueryUseCase.getDailyRanking(MEMBER_ID, 3L))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_ALREADY_ENDED));

        mockMvc.perform(get("/api/leagues/3/daily-ranking").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("212"));
    }

    @Test
    @DisplayName("로그인하지 않으면 일일 랭킹을 조회할 수 없다")
    void unauthenticated() throws Exception {
        mockMvc.perform(get("/api/leagues/3/daily-ranking"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));

        then(dailyRankingQueryUseCase).should(never()).getDailyRanking(anyLong(), anyLong());
    }

    private static RequestPostProcessor loginMember() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new LoginMember(MEMBER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
