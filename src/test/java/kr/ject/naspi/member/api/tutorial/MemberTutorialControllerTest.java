package kr.ject.naspi.member.api.tutorial;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.common.security.SecurityConfig;
import kr.ject.naspi.member.application.MemberService;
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

@ActiveProfiles("test")
@WebMvcTest(MemberTutorialController.class)
@Import(SecurityConfig.class)
class MemberTutorialControllerTest {

    private static final long MEMBER_ID = 7L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private AuthenticationSuccessHandler kakaoLoginSuccessHandler;

    @Test
    @DisplayName("로그인한 회원은 자신의 튜토리얼을 완료할 수 있다")
    void complete() throws Exception {
        mockMvc.perform(post("/api/members/me/tutorial/complete")
                        .with(authentication(UsernamePasswordAuthenticationToken.authenticated(
                                new LoginMember(MEMBER_ID), null,
                                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"));

        then(memberService).should().completeTutorial(MEMBER_ID);
    }

    @Test
    @DisplayName("로그인하지 않으면 튜토리얼을 완료할 수 없다")
    void completeWithoutLogin() throws Exception {
        mockMvc.perform(post("/api/members/me/tutorial/complete"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("003"));

        then(memberService).should(never()).completeTutorial(anyLong());
    }
}
