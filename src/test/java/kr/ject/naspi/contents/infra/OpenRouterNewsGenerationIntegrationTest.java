package kr.ject.naspi.contents.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.util.List;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsSource;
import kr.ject.naspi.contents.domain.ReportNewsGenerationResult;
import kr.ject.naspi.contents.domain.ReportNewsSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * 아래 입력값으로 실제 OpenRouter를 호출해 공시 기반 뉴스·제보 뉴스를 생성하고 결과를 출력한다. 프롬프트나 모델을
 * 바꿨을 때 결과를 눈으로 확인하는 용도다. 입력값은 상수를 고쳐서 바꾼다.
 *
 * <p>API 키·모델은 앱과 같이 {@code application.yaml}의 {@code naspi.ai.openrouter} 설정에서 읽는다
 * (환경 변수 {@code OPENROUTER_API_KEY}, {@code OPENROUTER_MODEL}이 있으면 그 값). 실제 API를 호출해 비용이
 * 들므로 CI(GitHub Actions는 {@code CI=true})에서는 실행하지 않고, API 키가 비어 있어도 건너뛴다.
 */
@DisabledIfEnvironmentVariable(named = "CI", matches = "true")
class OpenRouterNewsGenerationIntegrationTest {

    // ===== 공시 기반 뉴스 입력 =====
    /** 공시한 종목 이름. 기사에서 공시 주체를 이 이름으로 부른다. */
    private static final String DISCLOSURE_STOCK_NAME = "수빈전자";
    private static final String DISCLOSURE_TITLE = "젝트게더";
    private static final String DISCLOSURE_BODY = "젝트게더 참가 개힘드러~~";
    /** 공시 첨부 이미지 URL (AI가 내려받을 수 있는 공개 URL). 없으면 빈 목록. */
    private static final List<String> DISCLOSURE_IMAGE_URLS = List.of();
    /** 같은 종목의 과거 공시 AI 요약본 (오래된 순). 첫 공시면 빈 목록. */
    private static final List<String> PAST_SUMMARIES = List.of("다이어트 시작 선언");

    // ===== 제보 뉴스 입력 =====
    private static final String REPORT_STOCK_NAME = "박민수";
    private static final String REPORTER_NAME = "최지우";
    private static final String REPORT_BODY = "민수가 오늘 회사에서 큰 계약을 따냈대요";
    /** 제보 첨부 이미지 URL (최대 4개). 없으면 빈 목록. */
    private static final List<String> REPORT_IMAGE_URLS = List.of();

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private OpenRouterProperties properties;
    private OpenRouterClient client;

    @BeforeEach
    void setUp() throws IOException {
        // 앱과 같은 설정 파일·환경 변수에서 OpenRouter 설정을 읽는다
        StandardEnvironment environment = new StandardEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yaml"))
                .forEach(environment.getPropertySources()::addLast);
        properties = Binder.get(environment)
                .bind("naspi.ai.openrouter", OpenRouterProperties.class)
                .get();
        assumeTrue(properties.apiKey() != null && !properties.apiKey().isBlank(),
                "OpenRouter API 키가 없어 건너뜀 (OPENROUTER_API_KEY 환경 변수 필요)");
        client = new OpenRouterClient(properties, ObservationRegistry.NOOP);
    }

    @Test
    @DisplayName("입력한 공시로 공시 기반 AI 뉴스를 생성한다")
    void generateDisclosureNews() {
        OpenRouterNewsGenerator generator =
                new OpenRouterNewsGenerator(client, jsonMapper, properties);

        NewsGenerationResult result = generator.generate(new NewsSource(DISCLOSURE_STOCK_NAME,
                DISCLOSURE_TITLE, DISCLOSURE_BODY, DISCLOSURE_IMAGE_URLS, PAST_SUMMARIES, false));

        printResult("공시 기반 뉴스", switch (result) {
            case NewsGenerationResult.Generated g -> List.of(
                    "결과: 생성",
                    "제목: " + g.title(),
                    "본문: " + g.body(),
                    "호재/악재: " + g.sentiment() + " " + g.sentimentPercent() + "%",
                    "공시 요약: " + g.summary());
            case NewsGenerationResult.Skipped s -> List.of(
                    "결과: 미생성",
                    "사유: " + s.reason());
            case NewsGenerationResult.Failed f -> List.of(
                    "결과: 실패",
                    "원인: " + f.reason());
        });
        assertThat(result).isNotInstanceOf(NewsGenerationResult.Failed.class);
    }

    @Test
    @DisplayName("입력한 제보로 제보 뉴스를 생성한다")
    void generateReportNews() {
        OpenRouterReportNewsGenerator generator =
                new OpenRouterReportNewsGenerator(client, jsonMapper, properties);

        ReportNewsGenerationResult result = generator.generate(new ReportNewsSource(
                REPORT_STOCK_NAME, REPORTER_NAME, REPORT_BODY, REPORT_IMAGE_URLS, false));

        printResult("제보 뉴스", switch (result) {
            case ReportNewsGenerationResult.Generated g -> List.of(
                    "결과: 생성",
                    "제목: " + g.title(),
                    "본문: " + g.body(),
                    "호재/악재: " + g.sentiment() + " " + g.sentimentPercent() + "%");
            case ReportNewsGenerationResult.Skipped s -> List.of(
                    "결과: 미생성");
            case ReportNewsGenerationResult.Failed f -> List.of(
                    "결과: 실패",
                    "원인: " + f.reason());
        });
        assertThat(result).isNotInstanceOf(ReportNewsGenerationResult.Failed.class);
    }

    private static void printResult(String label, List<String> lines) {
        String divider = "=".repeat(60);
        StringBuilder out = new StringBuilder()
                .append('\n').append(divider).append('\n')
                .append(" [").append(label).append("]\n")
                .append(divider).append('\n');
        // 여러 줄인 값(예: 본문 끝의 제보자 줄)도 들여쓰기를 맞춘다
        lines.forEach(line -> out.append("  ").append(line.replace("\n", "\n      "))
                .append('\n'));
        out.append(divider);
        System.out.println(out);
    }
}
