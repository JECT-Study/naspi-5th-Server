package kr.ject.naspi.contents.infra;

import static kr.ject.naspi.contents.infra.AiResources.read;
import static kr.ject.naspi.contents.infra.AiResources.sentiment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsGenerator;
import kr.ject.naspi.contents.domain.NewsSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenRouter 로 AI 공시브리핑을 생성한다.
 *
 * <p>프롬프트는 {@code ai/news/system-prompt.txt}, 응답 형식은 {@code ai/news/response-schema.json},
 * 작성 예시는 {@code ai/news/examples.json}, 강제 생성 때 더하는 규칙은 {@code ai/force-rule.txt} 에 둔다.
 * 응답 형식이 바뀌면 {@link Output} 과 예시도 함께 바꾼다.
 *
 * <p>작성 예시는 실제 요청 앞에 user·assistant 대화로 넣어(few-shot) 문체·분량·형식의 통일성을 유지한다.
 */
@Slf4j
@Component
class OpenRouterNewsGenerator implements NewsGenerator {

    private static final String SCHEMA_NAME = "news_briefing";

    private final OpenRouterClient client;
    private final JsonMapper jsonMapper;
    private final String model;
    private final Map<String, Object> responseSchema;
    /** system 프롬프트와 작성 예시 대화. 모든 요청에 같은 순서로 앞에 붙는다. */
    private final List<OpenRouterRequest.Message> leadingMessages;
    /** 강제 생성 요청의 앞에 붙는 대화. 강제 생성 규칙을 더하고 미생성 예시는 뺀다. */
    private final List<OpenRouterRequest.Message> forcedLeadingMessages;

    OpenRouterNewsGenerator(OpenRouterClient client, JsonMapper jsonMapper,
                            OpenRouterProperties properties) {
        this.client = client;
        this.jsonMapper = jsonMapper;
        this.model = properties.model();
        this.responseSchema = jsonMapper.readValue(read("ai/news/response-schema.json"),
                new TypeReference<>() {});
        String systemPrompt = read("ai/news/system-prompt.txt");
        List<Example> examples = jsonMapper.readValue(read("ai/news/examples.json"),
                new TypeReference<>() {});
        this.leadingMessages = leadingMessages(systemPrompt, examples);
        this.forcedLeadingMessages = leadingMessages(
                systemPrompt + "\n" + read("ai/force-rule.txt"),
                examples.stream().filter(example -> example.output().publishable()).toList());
    }

    private List<OpenRouterRequest.Message> leadingMessages(String systemPrompt,
                                                            List<Example> examples) {
        List<OpenRouterRequest.Message> messages = new ArrayList<>();
        messages.add(OpenRouterRequest.Message.system(systemPrompt));
        messages.addAll(exampleMessages(examples));
        return List.copyOf(messages);
    }

    /**
     * 작성 예시를 user·assistant 대화로 바꾼다. 예시 출력도 실제 응답과 같은 검증을 통과해야 한다
     * (제목 30자 초과 같은 잘못된 예시를 넣으면 애플리케이션 시작에 실패한다).
     */
    private List<OpenRouterRequest.Message> exampleMessages(List<Example> examples) {
        List<OpenRouterRequest.Message> messages = new ArrayList<>();
        for (Example example : examples) {
            String output = jsonMapper.writeValueAsString(example.output());
            toResult(output, false);
            messages.add(OpenRouterRequest.Message.user(userContent(example.input())));
            messages.add(OpenRouterRequest.Message.assistant(output));
        }
        return messages;
    }

    @Override
    public NewsGenerationResult generate(NewsSource source) {
        // system 프롬프트 + 작성 예시
        List<OpenRouterRequest.Message> messages = new ArrayList<>(
                source.forced() ? forcedLeadingMessages : leadingMessages);
        // 이번 공시
        messages.add(OpenRouterRequest.Message.user(userContent(source)));
        OpenRouterRequest request = OpenRouterRequest.withJsonSchema(model, messages,
                SCHEMA_NAME, responseSchema);
        try {
            // 실패 시 client 안에서 최대 3회 시도
            return client.complete(request, content -> toResult(content, source.forced()));
        } catch (RuntimeException e) {
            log.warn("AI 공시브리핑 생성 실패", e);
            return new NewsGenerationResult.Failed(e.getMessage());
        }
    }

    private static List<OpenRouterRequest.ContentPart> userContent(NewsSource source) {
        List<String> summaries = source.pastSummaries();
        String pastSummaries = summaries.isEmpty() ? "(없음)"
                : IntStream.range(0, summaries.size())
                        .mapToObj(i -> (i + 1) + ". " + summaries.get(i))
                        .collect(Collectors.joining("\n"));
        List<OpenRouterRequest.ContentPart> parts = new ArrayList<>();
        parts.add(OpenRouterRequest.ContentPart.text("""
                <past_summaries>
                %s
                </past_summaries>
                <disclosure>
                <stock_name>%s</stock_name>
                <title>%s</title>
                <body>%s</body>
                <image_count>%d</image_count>
                </disclosure>""".formatted(pastSummaries, source.stockName(),
                source.title(), source.body(), source.imageUrls().size())));
        source.imageUrls().forEach(url -> parts.add(OpenRouterRequest.ContentPart.image(url)));
        return parts;
    }

    /**
     * AI 응답(JSON 문자열)을 결과로 바꾼다. 형식이 틀리거나 검증에 실패하면 예외를 던져 재시도하게 한다.
     * 강제 생성인데 미생성으로 응답한 경우도 재시도한다.
     */
    NewsGenerationResult toResult(String content, boolean forced) {
        Output output = jsonMapper.readValue(content, Output.class);
        if (output.publishable() == null) {
            throw new IllegalArgumentException("publishable 값이 없습니다: " + content);
        }
        if (!output.publishable()) {
            if (forced) {
                throw new IllegalArgumentException("강제 생성인데 미생성으로 응답했습니다: " + content);
            }
            return new NewsGenerationResult.Skipped(output.reason());
        }
        return new NewsGenerationResult.Generated(output.title(), output.body(),
                sentiment(output.sentiment()), output.sentimentPercent(), output.summary());
    }

    /**
     * {@code response-schema.json} 에 맞춘 AI 응답. 미생성이면 reason 만 의미가 있다.
     * publishable 은 누락을 실패로 보기 위해 {@link Boolean} 으로 받는다 (기본값 false 면 미생성으로 오인한다).
     * 예시 출력을 직렬화할 때 스키마와 같은 순서(판단 → 기사 → 요약)가 되도록 순서를 고정한다.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonPropertyOrder({"publishable", "reason", "title", "body", "sentiment",
            "sentimentPercent", "summary"})
    record Output(Boolean publishable, String reason, String title, String body,
                  String sentiment, Integer sentimentPercent, String summary) {
    }

    /**
     * {@code examples.json} 의 작성 예시 하나.
     *
     * @param input 예시 공시
     * @param output 예시 공시에 대한 모범 응답
     */
    record Example(NewsSource input, Output output) {
    }
}
