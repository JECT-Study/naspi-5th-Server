package kr.ject.naspi.trade.api.execution;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.common.security.SecurityConfig;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.trade.application.TradeResult;
import kr.ject.naspi.trade.application.TradeService;
import kr.ject.naspi.trade.domain.TradeSide;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@ActiveProfiles("test")
@WebMvcTest(TradeController.class)
@Import(SecurityConfig.class)
class TradeControllerTest {

    private static final String URL = "/api/leagues/3/trades";
    private static final String BODY =
            "{\"stockId\": 5, \"side\": \"BUY\", \"quantity\": 10, \"requestId\": \"r1\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TradeService tradeService;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("수량만 입력해 현재가로 매수·매도하고, 체결 결과를 응답으로 받는다")
    void trade() throws Exception {
        given(tradeService.trade(7L, 3L, 5L, TradeSide.BUY, 10, "r1"))
                .willReturn(new TradeResult(11L, 5L, TradeSide.BUY, 112_000, 10, 1_120_000,
                        LocalDateTime.of(2026, 11, 17, 10, 0, 1)));

        mockMvc.perform(post(URL).with(loginMember())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.tradeId").value(11))
                .andExpect(jsonPath("$.data.stockId").value(5))
                .andExpect(jsonPath("$.data.side").value("BUY"))
                .andExpect(jsonPath("$.data.price").value(112_000))
                .andExpect(jsonPath("$.data.quantity").value(10))
                .andExpect(jsonPath("$.data.amount").value(1_120_000))
                .andExpect(jsonPath("$.data.executedAt").value("2026-11-17T10:00:01"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"stockId\": 5, \"quantity\": 10, \"requestId\": \"r1\"}",
        "{\"stockId\": 5, \"side\": \"BUY\", \"quantity\": 10}",
        "{\"stockId\": 5, \"side\": \"BUY\", \"quantity\": 10, \"requestId\": \" \"}"
    })
    @DisplayName("매매 구분이나 요청 ID가 없으면 잘못된 요청으로 응답하고 체결하지 않는다")
    void rejectMissingField(String body) throws Exception {
        assertInvalid(body);
    }

    @Test
    @DisplayName("요청 ID가 64자를 넘으면 잘못된 요청으로 응답하고 체결하지 않는다")
    void rejectLongRequestId() throws Exception {
        assertInvalid(BODY.replace("r1", "r".repeat(65)));
    }

    @Test
    @DisplayName("현금이 부족하면 부족 사유를 응답한다")
    void insufficientDeposit() throws Exception {
        given(tradeService.trade(anyLong(), anyLong(), anyLong(), any(), anyLong(), any()))
                .willThrow(new NaspiBizException(ErrorCode.INSUFFICIENT_DEPOSIT));

        mockMvc.perform(post(URL).with(loginMember())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("401"));
    }

    @Test
    @DisplayName("로그인하지 않으면 매수·매도할 수 없다")
    void withoutLogin() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));
    }

    private void assertInvalid(String body) throws Exception {
        mockMvc.perform(post(URL).with(loginMember())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("001"));
        then(tradeService).shouldHaveNoInteractions();
    }

    private RequestPostProcessor loginMember() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new LoginMember(7L), null, List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
