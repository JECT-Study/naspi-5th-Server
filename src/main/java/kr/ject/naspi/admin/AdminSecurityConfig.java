package kr.ject.naspi.admin;

import kr.ject.naspi.common.security.SwaggerAuthProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/**
 * 어드민 화면({@code /admin/**})을 Swagger 계정의 HTTP Basic 로그인으로 보호한다.
 *
 * <p>세션을 만들지 않는다. CSRF 토큰은 세션 대신 {@code /admin} 경로 쿠키에 둔다.
 *
 * <p>로그인 창은 {@code /admin/} 아래에서만 띄운다. 브라우저는 로그인 창이 뜬 URL의 디렉터리 아래에만 계정을 붙여
 * 보내므로, {@code /admin}(디렉터리 {@code /})에서 로그인하면 {@code /favicon.ico} 같은 사이트 루트 요청에도
 * 계정이 붙는다. 그 요청이 기본 체인에서 401을 받으면 브라우저가 저장한 계정을 지워 페이지를 옮길 때마다 다시
 * 로그인해야 한다. 그래서 {@code /admin}은 인증 없이 {@code /admin/}으로 보낸다
 * ({@code AdminHomeController}).
 */
@Configuration
@Profile(AdminProfiles.ENABLED)
class AdminSecurityConfig {

    private static final String ADMIN_ROLE = "ADMIN";
    private static final String REALM = "naspi admin";

    @Bean
    @Order(3)
    SecurityFilterChain adminSecurityFilterChain(
            HttpSecurity http, SwaggerAuthProperties swaggerAuthProperties) {
        PasswordEncoder passwordEncoder =
                PasswordEncoderFactories.createDelegatingPasswordEncoder();
        UserDetails admin = User.withUsername(swaggerAuthProperties.username())
                .password(passwordEncoder.encode(swaggerAuthProperties.password()))
                .roles(ADMIN_ROLE)
                .build();
        CookieCsrfTokenRepository csrfTokenRepository = new CookieCsrfTokenRepository();
        csrfTokenRepository.setCookiePath("/admin");
        http
                .securityMatcher("/admin/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/admin").permitAll()
                        .anyRequest().hasRole(ADMIN_ROLE))
                .httpBasic(basic -> basic.realmName(REALM))
                .userDetailsService(new InMemoryUserDetailsManager(admin))
                // 어드민은 세션을 쓰지 않는다. 인증할 때 세션 ID를 바꾸지 않아야 같은 브라우저의 회원 세션이
                // 어드민 요청마다 교체되지 않는다
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                        .sessionFixation(fixation -> fixation.none()))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository));
        return http.build();
    }
}
