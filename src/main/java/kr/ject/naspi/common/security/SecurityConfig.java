package kr.ject.naspi.common.security;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * 카카오 로그인과 세션 인증 설정.
 *
 * <p>카카오 인증은 Spring Security OAuth2 로그인이 처리하고, 로그인 정보는 세션에 저장된다.
 * 세션은 Spring Session을 통해 Redis에 보관되어 서버가 여러 대여도 같은 세션을 공유한다.
 *
 * <pre>
 * 프론트 로그인 버튼 → GET /oauth2/authorization/kakao (Referer 의 프론트 출처를 세션에 저장) → 카카오 인가 페이지
 *   → GET /login/oauth2/code/kakao (카카오 콜백)
 *   → 기존 회원: 로그인 후 로그인 완료 경로로 이동
 *   → 신규 회원: 카카오 이름으로 자동 가입, 로그인 후 로그인 완료 경로로 이동
 *   → 카카오 이름에 한글이 없는 신규 회원: 가입 대기 상태로 이름 입력 경로로 이동 → POST /api/members/signup
 * </pre>
 *
 * <p>이동할 경로의 출처는 로그인을 시작한 프론트 출처다. 허용 출처가 아니거나 알 수 없으면 허용 출처의 첫 번째로 이동한다
 * ({@link LoginRedirect}).
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties({AuthProperties.class, CorsProperties.class,
    SwaggerAuthProperties.class})
public class SecurityConfig {

    /** Swagger UI·API 문서 경로. HTTP Basic 로그인으로 보호한다. */
    private static final String[] SWAGGER_PATHS = {
        "/swagger-ui.html",
        "/swagger-ui/**",
        "/v3/api-docs/**",
    };

    private static final String SWAGGER_ROLE = "SWAGGER";

    /** 브라우저·크롤러가 자동으로 요청하는 경로. 세션을 건드리지 않도록 별도 체인에서 허용한다. */
    private static final String[] BROWSER_AUTO_REQUEST_PATHS = {
        "/favicon.ico",
        "/robots.txt",
        "/.well-known/**",
        "/apple-touch-icon*.png",
    };

    /** 로그인하지 않아도 접근할 수 있는 경로. */
    private static final String[] PUBLIC_PATHS = {
        "/oauth2/authorization/**",
        "/login/oauth2/code/**",
        "/api/members/signup",
        "/api/auth/logout",
        // 테스트 전용. 허용 프로필이 아니면 컨트롤러가 등록되지 않아 404가 된다.
        "/api/auth/mock-login",
        "/error",
    };

    /**
     * H2 콘솔({@code /h2-console}) 접근을 허용한다. 로컬에서 H2 콘솔을 켰을 때만 등록된다.
     *
     * <p>콘솔 화면은 iframe으로 그려지므로 같은 출처의 frame을 허용한다.
     *
     * @param http 보안 설정 빌더
     * @return H2 콘솔 경로 전용 보안 필터 체인
     */
    @Bean
    @Order(0)
    @ConditionalOnBooleanProperty("spring.h2.console.enabled")
    public SecurityFilterChain h2ConsoleSecurityFilterChain(HttpSecurity http) {
        http
                .securityMatcher("/h2-console/**")
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        return http.build();
    }

    /**
     * Swagger UI·API 문서를 HTTP Basic 로그인으로 보호한다.
     *
     * <p>회원 로그인(카카오, 세션)과 분리된 개발자용 계정을 쓴다. 브라우저가 로그인 창으로 계정을 받아 요청마다 보내므로
     * 세션을 만들지 않는다. Swagger에서 API를 호출할 때는 회원 세션 쿠키가 별도로 쓰인다.
     *
     * @param http 보안 설정 빌더
     * @param swaggerAuthProperties Swagger 접속 계정
     * @return Swagger 경로 전용 보안 필터 체인
     */
    @Bean
    @Order(1)
    public SecurityFilterChain swaggerSecurityFilterChain(
            HttpSecurity http, SwaggerAuthProperties swaggerAuthProperties) {
        PasswordEncoder passwordEncoder =
                PasswordEncoderFactories.createDelegatingPasswordEncoder();
        UserDetails swaggerUser = User.withUsername(swaggerAuthProperties.username())
                .password(passwordEncoder.encode(swaggerAuthProperties.password()))
                .roles(SWAGGER_ROLE)
                .build();
        http
                .securityMatcher(SWAGGER_PATHS)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole(SWAGGER_ROLE))
                .httpBasic(Customizer.withDefaults())
                .userDetailsService(new InMemoryUserDetailsManager(swaggerUser))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /**
     * 헬스체크·메트릭 경로를 인증 없이 허용한다.
     *
     * <p>대상은 management 포트의 actuator 엔드포인트와 메인 포트의 k8s probe 경로({@code /livez},
     * {@code /readyz})다. management 포트가 분리되어 있으면 {@link EndpointRequest}는 management 포트로
     * 들어온 요청에만 일치하므로, 외부에 공개된 메인 포트의 {@code /actuator/**}는 기본 체인에서 인증을 요구한다.
     *
     * @param http 보안 설정 빌더
     * @return 관측성 경로 전용 보안 필터 체인
     */
    @Bean
    @Order(2)
    public SecurityFilterChain observabilitySecurityFilterChain(HttpSecurity http) {
        http
                .securityMatchers(matchers -> matchers
                        .requestMatchers(EndpointRequest.toAnyEndpoint())
                        .requestMatchers("/livez", "/readyz"))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /**
     * 브라우저·크롤러가 자동으로 보내는 요청({@code /favicon.ico}, {@code /robots.txt},
     * {@code /.well-known/**} 등)을 인증 없이 허용한다.
     *
     * <p>세션을 읽거나 만들지 않고 요청 캐시도 쓰지 않아, 이 요청들이 로그인 세션에 영향을 주지 않는다.
     * 응답할 리소스가 없으면 404로 응답한다.
     *
     * @param http 보안 설정 빌더
     * @return 브라우저 자동 요청 경로 전용 보안 필터 체인
     */
    @Bean
    @Order(3)
    public SecurityFilterChain browserAutoRequestSecurityFilterChain(HttpSecurity http) {
        http
                .securityMatcher(BROWSER_AUTO_REQUEST_PATHS)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /**
     * 요청에 적용할 보안 규칙을 정의한다.
     *
     * @param http 보안 설정 빌더
     * @param kakaoLoginSuccessHandler 카카오 인증 성공 후 회원 로그인/가입 대기 처리
     * @param authProperties 로그인 설정
     * @param loginRedirect 로그인을 시작한 프론트 출처 저장·이동
     * @param clientRegistrationRepository 카카오 OAuth2 클라이언트 등록 정보
     * @param jsonMapper 401 응답 본문 변환
     * @param securityContextRepository 인증 정보 저장소
     * @return 보안 필터 체인
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthenticationSuccessHandler kakaoLoginSuccessHandler,
            AuthProperties authProperties,
            LoginRedirect loginRedirect,
            ClientRegistrationRepository clientRegistrationRepository,
            JsonMapper jsonMapper,
            SecurityContextRepository securityContextRepository) {
        http
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .securityContext(context -> context
                        .securityContextRepository(securityContextRepository))
                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestResolver(
                                        new OriginSavingAuthorizationRequestResolver(
                                                clientRegistrationRepository, loginRedirect)))
                        .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                        .successHandler(kakaoLoginSuccessHandler)
                        .failureHandler((request, response, exception) -> loginRedirect.redirect(
                                request, response, authProperties.redirect().loginFailurePath())))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(new JsonAuthenticationEntryPoint(jsonMapper)))
                // 로그아웃은 공통 응답 형식과 API 문서를 위해 컨트롤러(POST /api/auth/logout)가 처리한다.
                .logout(AbstractHttpConfigurer::disable)
                // 프론트(naspi.my)와 API(api.naspi.my)는 같은 사이트이므로 SameSite=Lax 쿠키를 전제로 비활성화한다.
                // TODO: CSRF 처리 방식 결정 (CookieCsrfTokenRepository 권장).
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /**
     * 카카오 로그인 후 로그인을 시작한 프론트 출처로 이동시키는 리다이렉트를 등록한다.
     *
     * @param corsProperties 이동을 허용할 프론트 출처
     * @return 로그인 리다이렉트
     */
    @Bean
    public LoginRedirect loginRedirect(CorsProperties corsProperties) {
        return new LoginRedirect(corsProperties);
    }

    /**
     * 프론트 출처에서 오는 API 호출을 허용하는 CORS 설정.
     *
     * <p>세션 쿠키를 함께 받도록 자격 증명을 허용한다. 프론트는 요청에
     * {@code credentials: 'include'}를 붙여야 한다.
     *
     * @param corsProperties CORS 설정
     * @return 모든 경로에 적용할 CORS 설정
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(corsProperties.allowedOrigins());
        // API는 GET, POST만 쓴다 (CLAUDE.md 코드 규칙). OPTIONS는 브라우저의 CORS 사전 요청용이다.
        configuration.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    /**
     * 인증 정보를 세션에 저장하는 저장소. 세션은 Spring Session을 통해 Redis에 저장된다.
     *
     * @return 세션 기반 인증 정보 저장소
     */
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }
}
