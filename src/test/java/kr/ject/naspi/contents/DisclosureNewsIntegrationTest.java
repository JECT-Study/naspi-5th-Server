package kr.ject.naspi.contents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsGenerator;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsSource;
import kr.ject.naspi.league.application.CreatedLeague;
import kr.ject.naspi.league.application.LeagueCreationUseCase;
import kr.ject.naspi.league.application.LeagueService;
import kr.ject.naspi.league.application.LeagueStartUseCase;
import kr.ject.naspi.market.application.StockListingService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.member.application.MemberAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * 공시 작성 API 호출부터 공시 기반 AI 뉴스가 비동기로 채워질 때까지 전체 흐름을 검증한다.
 *
 * <p>회원 가입, 리그 생성·입장·상장·시작은 실제 서비스로 준비하고, 외부 AI 호출({@link NewsGenerator})만 대체한다.
 * 뉴스는 공시 커밋 후 별도 스레드에서 생성되므로 공시 조회 API로 상태가 바뀔 때까지 기다린다.
 * 테스트에는 Redis가 없으므로 Redis 세션 자동 설정을 끈다.
 */
@ActiveProfiles("test")
@SpringBootTest(properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.session.data.redis.autoconfigure"
        + ".SessionDataRedisAutoConfiguration")
@AutoConfigureMockMvc
class DisclosureNewsIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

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
    private StockQueryService stockQueryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private NewsGenerator newsGenerator;

    private long hostMemberId;
    private long leagueId;
    private long hostStockId;

    @BeforeEach
    void startLeague() {
        hostMemberId = signUp("방장");
        long secondMemberId = signUp("참여자");
        long thirdMemberId = signUp("구경꾼");

        CreatedLeague league = leagueCreationUseCase.create(hostMemberId, "공시리그", "방장주",
                "방장 종목");
        leagueId = league.leagueId();
        leagueService.join(secondMemberId, league.inviteCode());
        leagueService.join(thirdMemberId, league.inviteCode());
        stockListingService.list(leagueId, secondMemberId, "참여주", "참여자 종목");
        stockListingService.list(leagueId, thirdMemberId, "구경주", "구경꾼 종목");
        leagueStartUseCase.start(hostMemberId, leagueId);

        hostStockId = stockQueryService.findAllByLeagueId(leagueId).stream()
                .filter(stock -> stock.listerPlayerId() == league.hostPlayerId())
                .findFirst()
                .orElseThrow()
                .stockId();
    }

    @Test
    @DisplayName("상장자가 공시를 작성하면 공시 내용으로 AI 뉴스가 생성되어 공시에 연결된 뉴스로 발행된다")
    void publishDisclosureGeneratesNews() throws Exception {
        given(newsGenerator.generate(any())).willReturn(new NewsGenerationResult.Generated(
                "방장 헬스 시작", "3개월 등록으로 체력 개선 기대", NewsSentiment.POSITIVE, 80,
                "헬스장 3개월 등록"));

        long disclosureId = publishDisclosure("헬스장 등록", "3개월 끊었습니다.");

        String detail = awaitNewsCompleted(disclosureId);
        assertThat(JsonPath.<String>read(detail, "$.data.news.status")).isEqualTo("PUBLISHED");
        assertThat(JsonPath.<String>read(detail, "$.data.news.title")).isEqualTo("방장 헬스 시작");
        assertThat(JsonPath.<String>read(detail, "$.data.news.body"))
                .isEqualTo("3개월 등록으로 체력 개선 기대");
        assertThat(JsonPath.<String>read(detail, "$.data.news.sentiment"))
                .isEqualTo("POSITIVE");
        then(newsGenerator).should().generate(new NewsSource("방장주", "헬스장 등록",
                "3개월 끊었습니다.", List.of(), List.of(), false));

        int newsId = JsonPath.read(detail, "$.data.news.newsId");
        mockMvc.perform(get("/api/leagues/{leagueId}/stocks/{stockId}/news/{newsId}",
                        leagueId, hostStockId, newsId)
                        .with(login(hostMemberId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andExpect(jsonPath("$.data.title").value("방장 헬스 시작"));
    }

    @Test
    @DisplayName("같은 종목의 다음 공시로 뉴스를 만들 때 이전 공시의 AI 요약본을 과거 맥락으로 넘긴다")
    void nextNewsUsesPastSummary() throws Exception {
        given(newsGenerator.generate(any()))
                .willReturn(new NewsGenerationResult.Generated("다이어트 선언", "체중 감량 목표",
                        NewsSentiment.POSITIVE, 80, "다이어트 선언"))
                .willReturn(new NewsGenerationResult.Generated("헬스 시작", "3개월 등록",
                        NewsSentiment.POSITIVE, 80, "헬스장 3개월 등록"));

        awaitNewsCompleted(publishDisclosure("다이어트 선언", "10kg 빼겠습니다."));
        awaitNewsCompleted(publishDisclosure("헬스장 등록", "3개월 끊었습니다."));

        then(newsGenerator).should().generate(new NewsSource("방장주", "헬스장 등록",
                "3개월 끊었습니다.", List.of(), List.of("다이어트 선언"), false));
    }

    @Test
    @DisplayName("AI 뉴스 생성이 실패해도 공시는 유지되고, 뉴스는 실패 상태로 남는다")
    void newsFailureKeepsDisclosure() throws Exception {
        given(newsGenerator.generate(any()))
                .willReturn(new NewsGenerationResult.Failed("timeout"));

        long disclosureId = publishDisclosure("헬스장 등록", "3개월 끊었습니다.");

        String detail = awaitNewsCompleted(disclosureId);
        assertThat(JsonPath.<String>read(detail, "$.data.title")).isEqualTo("헬스장 등록");
        assertThat(JsonPath.<String>read(detail, "$.data.news.status")).isEqualTo("FAILED");
        assertThat(JsonPath.<String>read(detail, "$.data.news.title")).isNull();
    }

    @Test
    @DisplayName("뉴스가 발행되면 주가가 변동되고, 공시를 삭제해도 이미 반영된 주가는 유지된다")
    void newsChangesPriceAndDeletionKeepsIt() throws Exception {
        given(newsGenerator.generate(any())).willReturn(new NewsGenerationResult.Generated(
                "방장 헬스 시작", "3개월 등록", NewsSentiment.POSITIVE, 99, "헬스장 3개월 등록"));
        long disclosureId = publishDisclosure("헬스장 등록", "3개월 끊었습니다.");
        awaitNewsCompleted(disclosureId);
        assertThat(hostStockPrice()).isEqualTo(112_000);

        mockMvc.perform(post("/api/leagues/{leagueId}/stocks/{stockId}/disclosures/"
                        + "{disclosureId}/delete", leagueId, hostStockId, disclosureId)
                        .with(login(hostMemberId))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"));

        assertThat(hostStockPrice()).isEqualTo(112_000);
    }

    @Test
    @DisplayName("뉴스를 생성하는 동안 상장자가 탈퇴해도 발행된 뉴스는 주가에 반영된다")
    void appliesNewsAfterListerWithdrawal() throws Exception {
        given(newsGenerator.generate(any())).willAnswer(invocation -> {
            leagueService.recordWithdrawal(hostMemberId);
            return new NewsGenerationResult.Generated("방장 부상", "헬스장 휴업",
                    NewsSentiment.NEGATIVE, 50, "헬스장 휴업");
        });

        awaitNewsCompleted(publishDisclosure("헬스장 휴업", "쉽니다."));

        assertThat(hostStockPrice()).isEqualTo(93_000);
    }

    /** 현재가 캐시를 거치지 않고 DB에 저장된 현재가를 읽는다. */
    private long hostStockPrice() {
        return jdbcTemplate.queryForObject("select current_price from stock where id = ?",
                Long.class, hostStockId);
    }

    private long signUp(String name) {
        return memberAuthService.joinWithInputName(
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE), name);
    }

    private long publishDisclosure(String title, String body) throws Exception {
        String response = mockMvc.perform(multipart(
                        "/api/leagues/{leagueId}/stocks/{stockId}/disclosures",
                        leagueId, hostStockId)
                        .param("title", title)
                        .param("body", body)
                        .with(login(hostMemberId))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("000"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<Number>read(response, "$.data.disclosureId").longValue();
    }

    /**
     * 공시 조회 API에 뉴스가 나타날 때까지 기다리고, 마지막 응답 본문을 돌려준다. 공시 조회는 발행·실패 뉴스만
     * 보여 주므로 생성 중(PENDING)인 동안 {@code news}는 null이다.
     */
    private String awaitNewsCompleted(long disclosureId) throws Exception {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (true) {
            String detail = mockMvc.perform(get(
                            "/api/leagues/{leagueId}/stocks/{stockId}/disclosures/{disclosureId}",
                            leagueId, hostStockId, disclosureId)
                            .with(login(hostMemberId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("000"))
                    .andReturn().getResponse().getContentAsString();
            if (JsonPath.read(detail, "$.data.news") != null) {
                return detail;
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("뉴스가 %s 안에 생성되지 않음: %s".formatted(TIMEOUT, detail));
            }
            Thread.sleep(50);
        }
    }

    private static RequestPostProcessor login(long memberId) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new LoginMember(memberId), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
    }
}
