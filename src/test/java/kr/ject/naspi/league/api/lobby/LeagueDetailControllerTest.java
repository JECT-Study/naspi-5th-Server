package kr.ject.naspi.league.api.lobby;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.common.security.SecurityConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueDetail;
import kr.ject.naspi.league.application.LeagueDetail.DetailPlayer;
import kr.ject.naspi.league.application.LeagueDetail.PlayerStock;
import kr.ject.naspi.league.application.LeagueDetailUseCase;
import kr.ject.naspi.league.application.LeagueTradingDay;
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
@WebMvcTest(LeagueDetailController.class)
@Import(SecurityConfig.class)
class LeagueDetailControllerTest {

    private static final long MEMBER_ID = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 10, 21, 0);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LeagueDetailUseCase leagueDetailUseCase;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("리그 플레이어는 리그 이름, 초대 코드, 대기실 만료 일시, 플레이어 목록과 각 참여자의 종목, "
            + "리그 시작 가능 여부, 본인 여부를 조회할 수 있다")
    void getDetail() throws Exception {
        given(leagueDetailUseCase.getDetail(MEMBER_ID, 3L)).willReturn(new LeagueDetail(3L,
                "우리 리그", "ABC1234", NOW.plusDays(7), false, null,
                List.of(new DetailPlayer(9L, "방장", false, true, true, NOW, NOW,
                                new PlayerStock(11L, "나스피", "소개", 1)),
                        new DetailPlayer(10L, "손님", true, false, false, NOW, null, null))));

        mockMvc.perform(get("/api/leagues/3/detail").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.name").value("우리 리그"))
                .andExpect(jsonPath("$.data.inviteCode").value("ABC1234"))
                .andExpect(jsonPath("$.data.waitingRoomExpiresAt").value("2026-11-17T21:00:00"))
                .andExpect(jsonPath("$.data.startable").value(false))
                .andExpect(jsonPath("$.data.tradingDay").isEmpty())
                .andExpect(jsonPath("$.data.players[0].me").value(false))
                .andExpect(jsonPath("$.data.players[1].me").value(true))
                .andExpect(jsonPath("$.data.players[0].host").value(true))
                .andExpect(jsonPath("$.data.players[0].listed").value(true))
                .andExpect(jsonPath("$.data.players[0].stock.name").value("나스피"))
                .andExpect(jsonPath("$.data.players[0].stock.stockColor").value(1))
                .andExpect(jsonPath("$.data.players[1].name").value("손님"))
                .andExpect(jsonPath("$.data.players[1].listed").value(false))
                .andExpect(jsonPath("$.data.players[1].stock").isEmpty());
    }

    @Test
    @DisplayName("시작된 리그는 현재 거래일차와 리그 종료 일시를 함께 조회할 수 있다")
    void getDetailOfStartedLeague() throws Exception {
        LeagueTradingDay tradingDay = new LeagueTradingDay(2, 7,
                LocalDateTime.of(2026, 11, 18, 9, 0), LocalDateTime.of(2026, 11, 16, 15, 0),
                LocalDateTime.of(2026, 11, 23, 9, 0));
        given(leagueDetailUseCase.getDetail(MEMBER_ID, 3L)).willReturn(new LeagueDetail(3L,
                "우리 리그", null, null, false, tradingDay,
                List.of(new DetailPlayer(9L, "방장", true, true, true, NOW, NOW,
                        new PlayerStock(11L, "나스피", "소개", 2)))));

        mockMvc.perform(get("/api/leagues/3/detail").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inviteCode").isEmpty())
                .andExpect(jsonPath("$.data.waitingRoomExpiresAt").isEmpty())
                .andExpect(jsonPath("$.data.tradingDay.dayNumber").value(2))
                .andExpect(jsonPath("$.data.tradingDay.totalDays").value(7))
                .andExpect(jsonPath("$.data.tradingDay.dayEndsAt").value("2026-11-18T09:00:00"))
                .andExpect(jsonPath("$.data.tradingDay.startedAt").value("2026-11-16T15:00:00"))
                .andExpect(jsonPath("$.data.tradingDay.endsAt").value("2026-11-23T09:00:00"));
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원이면 권한 없음 코드로 응답한다")
    void getDetailByOutsider() throws Exception {
        given(leagueDetailUseCase.getDetail(MEMBER_ID, 3L))
                .willThrow(new NaspiBizException(ErrorCode.FORBIDDEN));

        mockMvc.perform(get("/api/leagues/3/detail").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("004"));
    }

    @Test
    @DisplayName("종료 시각이 지난 리그면 이미 종료된 리그 코드로 응답한다 (결과 페이지만 열린다)")
    void endedLeague() throws Exception {
        given(leagueDetailUseCase.getDetail(MEMBER_ID, 3L))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_ALREADY_ENDED));

        mockMvc.perform(get("/api/leagues/3/detail").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("212"));
    }

    @Test
    @DisplayName("로그인하지 않으면 리그 상세를 조회할 수 없다")
    void getDetailWithoutLogin() throws Exception {
        mockMvc.perform(get("/api/leagues/3/detail"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));

        then(leagueDetailUseCase).should(never()).getDetail(anyLong(), anyLong());
    }

    private static RequestPostProcessor loginMember() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new LoginMember(MEMBER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
