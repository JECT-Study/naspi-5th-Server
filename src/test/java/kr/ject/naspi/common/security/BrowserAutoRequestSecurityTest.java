package kr.ject.naspi.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/**
 * 실제 서버를 띄워 브라우저·크롤러 자동 요청 경로의 보안 규칙을 검증한다.
 *
 * <p>테스트에는 Redis가 없으므로 Redis 세션 자동 설정을 뺀다.
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.autoconfigure.exclude="
            + "org.springframework.boot.session.data.redis.autoconfigure"
            + ".SessionDataRedisAutoConfiguration",
})
class BrowserAutoRequestSecurityTest {

    @LocalServerPort
    private int port;

    @ParameterizedTest
    @ValueSource(strings = {
        "/favicon.ico",
        "/.well-known/appspecific/com.chrome.devtools.json",
        "/.well-known/security.txt",
        "/apple-touch-icon.png",
        "/apple-touch-icon-precomposed.png",
    })
    @DisplayName("브라우저가 자동으로 요청하는 경로는 인증 없이 404로 응답하고 세션 쿠키를 내리지 않는다")
    void browserAutoRequestReturnsNotFound(String path) {
        Response response = get(path);

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.setCookie()).isNull();
    }

    @Test
    @DisplayName("robots.txt 는 인증 없이 모든 수집을 금지하는 내용으로 응답한다")
    void robotsTxt() {
        Response response = get("/robots.txt");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("User-agent: *", "Disallow: /");
        assertThat(response.setCookie()).isNull();
    }

    @Test
    @DisplayName("다른 경로는 여전히 로그인을 요구한다")
    void otherPathsStillRequireLogin() {
        assertThat(get("/api/members/me").status()).isEqualTo(401);
    }

    private Response get(String path) {
        return RestClient.create("http://localhost:" + port).get().uri(path)
                .exchange((request, response) -> new Response(
                        response.getStatusCode().value(),
                        response.getHeaders().getFirst(HttpHeaders.SET_COOKIE),
                        new String(response.getBody().readAllBytes())));
    }

    private record Response(int status, String setCookie, String body) {
    }
}
