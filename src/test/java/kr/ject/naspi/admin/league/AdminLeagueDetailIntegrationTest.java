package kr.ject.naspi.admin.league;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.ject.naspi.league.application.CreatedLeague;
import kr.ject.naspi.league.application.LeagueCreationUseCase;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.LeagueService;
import kr.ject.naspi.league.application.LeagueStartUseCase;
import kr.ject.naspi.market.application.StockListingService;
import kr.ject.naspi.member.application.MemberAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 실제 서비스로 시작한 리그를 어드민 상세 화면에서 다음 거래일로 넘기는 흐름을 검증한다. */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.session.data.redis.autoconfigure"
        + ".SessionDataRedisAutoConfiguration")
@AutoConfigureMockMvc
class AdminLeagueDetailIntegrationTest {

    private static final String DETAIL = "/admin/leagues/{leagueId}";
    private static final String CHANGE = DETAIL + "/next-trading-day";

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberAuthService memberAuthService;

    @Autowired
    private LeagueCreationUseCase leagueCreationUseCase;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private StockListingService stockListingService;

    @Autowired
    private LeagueStartUseCase leagueStartUseCase;

    @Autowired
    private LeagueQueryService leagueQueryService;

    private long hostMemberId;
    private long leagueId;

    @BeforeEach
    void createLeague() {
        hostMemberId = signUp("방장");
        CreatedLeague league = leagueCreationUseCase.create(hostMemberId, "전환리그", "방장주",
                "방장 종목");
        leagueId = league.leagueId();
        for (String name : new String[] {"참여자", "구경꾼"}) {
            long memberId = signUp(name);
            leagueService.join(memberId, league.inviteCode());
            stockListingService.list(leagueId, memberId, name + "주", "종목 소개");
        }
    }

    @Test
    @DisplayName("진행 중인 리그 상세에서 버튼을 누르면 다음 거래일로 전환되고 바뀐 거래일과 결과 문구가 보인다")
    void changesFromDetailPage() throws Exception {
        leagueStartUseCase.start(hostMemberId, leagueId);
        mockMvc.perform(get(DETAIL, leagueId).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("현재 1일차")))
                .andExpect(content().string(containsString("다음 거래일로 전환")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));

        mockMvc.perform(post(CHANGE, leagueId).param("currentDay", "1").with(admin()).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/leagues/" + leagueId + "?result=CHANGED"));

        mockMvc.perform(get(DETAIL, leagueId).param("result", "CHANGED").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("현재 2일차")))
                .andExpect(content().string(
                        containsString(TradingDayChangeResult.CHANGED.getMessage())));
    }

    @Test
    @DisplayName("대기실 리그 상세에는 거래일 전환 버튼이 보이지 않는다")
    void hidesButtonBeforeStart() throws Exception {
        mockMvc.perform(get(DETAIL, leagueId).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("next-trading-day"))));
    }

    @Test
    @DisplayName("어드민 로그인이나 CSRF 토큰이 없으면 거래일을 전환할 수 없다")
    void requiresLoginAndCsrf() throws Exception {
        leagueStartUseCase.start(hostMemberId, leagueId);

        mockMvc.perform(post(CHANGE, leagueId).param("currentDay", "1").with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(CHANGE, leagueId).param("currentDay", "1").with(admin()))
                .andExpect(status().isForbidden());

        assertThat(leagueQueryService.findCurrentTradingDay(leagueId).orElseThrow().dayNumber())
                .isEqualTo(1);
    }

    /** MockMvc는 폼 본문을 거치지 않고 파라미터를 넣으므로, 화면의 폼이 실제로 전송되는지는 실제 서버로 확인한다. */
    @Test
    @DisplayName("브라우저처럼 화면의 폼을 그대로 전송하면 요청 로그 필터를 거쳐도 거래일이 전환된다")
    void submitsRenderedForm() throws Exception {
        leagueStartUseCase.start(hostMemberId, leagueId);
        String detailUrl = "http://localhost:" + port + "/admin/leagues/" + leagueId;
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> page = client.send(request(detailUrl).build(),
                    HttpResponse.BodyHandlers.ofString());
            Matcher form = Pattern.compile("<form[^>]*next-trading-day[^>]*>").matcher(page.body());
            assertThat(form.find()).isTrue();
            boolean multipart = form.group().contains("enctype=\"multipart/form-data\"");
            Matcher csrf = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"")
                    .matcher(page.body());
            assertThat(csrf.find()).isTrue();

            HttpResponse<String> changed = client.send(request(detailUrl + "/next-trading-day")
                            .header("Cookie", page.headers().firstValue("Set-Cookie").orElseThrow()
                                    .split(";")[0])
                            .header("Content-Type", multipart
                                    ? "multipart/form-data; boundary=form"
                                    : "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(multipart
                                    ? part("_csrf", csrf.group(1)) + part("currentDay", "1")
                                            + "--form--\r\n"
                                    : "currentDay=1&_csrf=" + csrf.group(1)))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(changed.statusCode()).isEqualTo(302);
            assertThat(changed.headers().firstValue("Location").orElseThrow())
                    .endsWith("?result=CHANGED");
        }
        assertThat(leagueQueryService.findCurrentTradingDay(leagueId).orElseThrow().dayNumber())
                .isEqualTo(2);
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "text/html")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                        "swagger-test:swagger-test-pw".getBytes(StandardCharsets.UTF_8)));
    }

    private static String part(String name, String value) {
        return "--form\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n";
    }

    private long signUp(String name) {
        return memberAuthService.joinWithInputName(
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE), name);
    }

    private static RequestPostProcessor admin() {
        return httpBasic("swagger-test", "swagger-test-pw");
    }
}
