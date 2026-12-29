package kr.ject.naspi.trade.api.history;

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
import kr.ject.naspi.trade.application.TradeHistory;
import kr.ject.naspi.trade.application.TradeHistoryService;
import kr.ject.naspi.trade.domain.TradeSide;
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
@WebMvcTest(TradeHistoryController.class)
@Import(SecurityConfig.class)
class TradeHistoryControllerTest {

    private static final String URL = "/api/leagues/3/trades";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TradeHistoryService tradeHistoryService;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("체결 내역은 종목, 매수·매도 구분, 체결 일시, 체결 단가, 체결 수량을 제공한다")
    void findMine() throws Exception {
        given(tradeHistoryService.findMine(7L, 3L, 5L)).willReturn(List.of(
                new TradeHistory(11L, 5L, "수빈전자", 3, TradeSide.SELL, 112_000, 10,
                        LocalDateTime.of(2026, 11, 17, 10, 0, 1))));

        mockMvc.perform(get(URL).param("stockId", "5").with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.trades[0].tradeId").value(11))
                .andExpect(jsonPath("$.data.trades[0].stockId").value(5))
                .andExpect(jsonPath("$.data.trades[0].stockName").value("수빈전자"))
                .andExpect(jsonPath("$.data.trades[0].stockColor").value(3))
                .andExpect(jsonPath("$.data.trades[0].side").value("SELL"))
                .andExpect(jsonPath("$.data.trades[0].price").value(112_000))
                .andExpect(jsonPath("$.data.trades[0].quantity").value(10))
                .andExpect(jsonPath("$.data.trades[0].executedAt")
                        .value("2026-11-17T10:00:01"));
    }

    @Test
    @DisplayName("종목을 지정하지 않으면 전체 종목을 조회하고, 체결이 없으면 빈 배열로 응답한다")
    void findAllStocks() throws Exception {
        given(tradeHistoryService.findMine(7L, 3L, null)).willReturn(List.of());

        mockMvc.perform(get(URL).with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trades").isEmpty());
    }

    @Test
    @DisplayName("종료된 리그의 체결 내역은 조회할 수 없다")
    void endedLeague() throws Exception {
        given(tradeHistoryService.findMine(7L, 3L, null))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_ALREADY_ENDED));

        mockMvc.perform(get(URL).with(loginMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("212"));
    }

    @Test
    @DisplayName("로그인하지 않으면 체결 내역을 조회할 수 없다")
    void withoutLogin() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));
    }

    private RequestPostProcessor loginMember() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new LoginMember(7L), null, List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
