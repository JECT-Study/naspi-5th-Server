package kr.ject.naspi.order.api.candle;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.BDDMockito.given;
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
import kr.ject.naspi.order.application.CandleInterval;
import kr.ject.naspi.order.application.CandleQueryService;
import kr.ject.naspi.order.application.CandleView;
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
@WebMvcTest(CandleController.class)
@Import(SecurityConfig.class)
class CandleControllerTest {

    private static final long MEMBER_ID = 7L;
    private static final String URL = "/api/leagues/3/stocks/5/candles";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CandleQueryService candleQueryService;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("캔들 응답 항목은 웹소켓 Candle과 같은 startedAt·openPrice·highPrice·lowPrice·"
            + "closePrice·volume 필드만 담는다")
    void getCandles() throws Exception {
        given(candleQueryService.getCandles(MEMBER_ID, 3L, 5L, CandleInterval.MINUTE_10))
                .willReturn(List.of(new CandleView(LocalDateTime.of(2026, 11, 9, 14, 20),
                        10_000, 10_300, 9_900, 10_100, 12)));

        mockMvc.perform(get(URL).param("interval", "MINUTE_10").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data[0].startedAt").value("2026-11-09T14:20:00"))
                .andExpect(jsonPath("$.data[0].openPrice").value(10_000))
                .andExpect(jsonPath("$.data[0].highPrice").value(10_300))
                .andExpect(jsonPath("$.data[0].lowPrice").value(9_900))
                .andExpect(jsonPath("$.data[0].closePrice").value(10_100))
                .andExpect(jsonPath("$.data[0].volume").value(12))
                .andExpect(jsonPath("$.data[0]", aMapWithSize(6)));
    }

    @Test
    @DisplayName("시작 전 리그는 빈 배열로 응답한다")
    void emptyCandles() throws Exception {
        given(candleQueryService.getCandles(MEMBER_ID, 3L, 5L, CandleInterval.DAY_1))
                .willReturn(List.of());

        mockMvc.perform(get(URL).param("interval", "DAY_1").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    @DisplayName("봉 단위가 없으면 400이다")
    void missingInterval() throws Exception {
        mockMvc.perform(get(URL).with(loginMember()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.getCode()));
    }

    @Test
    @DisplayName("봉 단위가 MINUTE_10·HOUR_1·DAY_1이 아니면 400이다")
    void invalidInterval() throws Exception {
        mockMvc.perform(get(URL).param("interval", "MINUTE_5").with(loginMember()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.getCode()));
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원의 조회는 거절한다")
    void forbidden() throws Exception {
        given(candleQueryService.getCandles(MEMBER_ID, 3L, 5L, CandleInterval.HOUR_1))
                .willThrow(new NaspiBizException(ErrorCode.FORBIDDEN));

        mockMvc.perform(get(URL).param("interval", "HOUR_1").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN.getCode()));
    }

    @Test
    @DisplayName("종료 시각이 지난 리그의 조회는 거절한다")
    void endedLeague() throws Exception {
        given(candleQueryService.getCandles(MEMBER_ID, 3L, 5L, CandleInterval.HOUR_1))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_ALREADY_ENDED));

        mockMvc.perform(get(URL).param("interval", "HOUR_1").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.LEAGUE_ALREADY_ENDED.getCode()));
    }

    @Test
    @DisplayName("로그인하지 않으면 조회할 수 없다")
    void withoutLogin() throws Exception {
        mockMvc.perform(get(URL).param("interval", "DAY_1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));
    }

    private RequestPostProcessor loginMember() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new LoginMember(MEMBER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
