package kr.ject.naspi.contents.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.contents.domain.Disclosure;
import kr.ject.naspi.contents.domain.DisclosureRepository;
import kr.ject.naspi.contents.domain.News;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsGenerator;
import kr.ject.naspi.contents.domain.NewsRepository;
import kr.ject.naspi.contents.domain.NewsSource;
import kr.ject.naspi.contents.domain.NewsStatus;
import kr.ject.naspi.league.application.LeagueMoment;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 공시 기반 AI 뉴스 생성. 생성 중(PENDING) 뉴스를 AI 결과로 채워 발행·미생성·실패 중 하나로 만든다.
 *
 * <p>정책 (docs/policies/v1/domain/contents.md "뉴스 - 공시 기반 AI 뉴스"): 실패는 최대 2회 자동 재시도하고
 * ({@link NewsGenerator}), 미생성은 재시도하지 않는다. 강제 생성으로 요청한
 * 뉴스는 미생성 없이 생성하거나 실패한다. 생성 결과와 관계없이 공시는 유지된다.
 *
 * <p>AI 호출 동안 DB 트랜잭션을 열어 두지 않으므로, 호출하는 쪽의 트랜잭션 안에서 부르면 안 된다.
 *
 * <p>TODO: PENDING에 멈춘 뉴스 복구 (CNT-07). 커밋 직후 서버가 종료되면 뉴스가 PENDING으로 남을 수 있다.
 */
@Slf4j
@Service
public class NewsGenerationService {

    private final NewsRepository newsRepository;
    private final DisclosureRepository disclosureRepository;
    private final ImageService imageService;
    private final NewsGenerator newsGenerator;
    private final StockQueryService stockQueryService;
    private final NewsPublisher newsPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 뉴스 생성 서비스를 만든다.
     *
     * @param newsRepository 뉴스 저장소
     * @param disclosureRepository 공시 저장소
     * @param imageService 공시 이미지 URL 발급
     * @param newsGenerator AI 뉴스 생성기
     * @param stockQueryService 공시한 종목 이름 조회
     * @param newsPublisher 발행 확정과 주가 반영
     * @param transactionManager 뉴스 저장 트랜잭션
     * @param clock 발행 일시 기준 시계
     * @param eventPublisher 생성 결과 이벤트 발행
     */
    public NewsGenerationService(NewsRepository newsRepository,
                                 DisclosureRepository disclosureRepository,
                                 ImageService imageService, NewsGenerator newsGenerator,
                                 StockQueryService stockQueryService,
                                 NewsPublisher newsPublisher,
                                 PlatformTransactionManager transactionManager,
                                 Clock clock, ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
        this.newsRepository = newsRepository;
        this.disclosureRepository = disclosureRepository;
        this.imageService = imageService;
        this.newsGenerator = newsGenerator;
        this.stockQueryService = stockQueryService;
        this.newsPublisher = newsPublisher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * 공시의 생성 중(PENDING) 뉴스를 AI로 채우고 상태를 갱신한다. 생성 중인 뉴스가 없으면 아무것도 하지 않는다.
     *
     * @param disclosureId 공시 ID
     */
    public void generate(long disclosureId) {
        Request request = transactionTemplate.execute(status -> prepare(disclosureId));
        if (request == null) {
            return;
        }

        // AI 뉴스 생성 시도
        NewsGenerationResult result = callGenerator(disclosureId, request);

        transactionTemplate.executeWithoutResult(
                status -> complete(request.leagueId(), disclosureId, result));
    }

    /**
     * AI에 넘길 공시 내용을 모은다. 생성 중인 뉴스가 없으면 null.
     */
    private Request prepare(long disclosureId) {
        News news = newsRepository.findByDisclosureId(disclosureId).orElse(null);
        if (news == null) {
            log.warn("공시에 생성 중 뉴스가 없음: disclosureId={}", disclosureId);
            return null;
        }
        if (news.getStatus() != NewsStatus.PENDING) {
            log.info("이미 결과가 반영된 뉴스: disclosureId={}, status={}", disclosureId,
                    news.getStatus());
            return null;
        }
        // 공시 정보 조회
        Disclosure disclosure = disclosureRepository.findById(disclosureId).orElseThrow();
        // 공시 요약 정보 조회
        List<String> pastSummaries = disclosureRepository.findAiSummariesBefore(
                disclosure.getLeagueId(), disclosure.getStockId(), disclosureId);
        return new Request(disclosure.getLeagueId(), disclosure.getStockId(),
                disclosure.getTitle().getValue(), disclosure.getBody().getValue(), pastSummaries,
                news.isForced());
    }

    /**
     * AI로 뉴스를 생성한다. 종목 이름 조회나 이미지 URL 발급이 실패하면 실패 결과를 돌려준다.
     */
    private NewsGenerationResult callGenerator(long disclosureId, Request request) {
        // 01. 종목 이름·공시 이미지 조회
        String stockName;
        List<String> imageUrls;
        try {
            stockName = stockName(request.leagueId(), request.stockId());
            // AI 제공자가 이미지를 직접 내려받는 주소
            imageUrls = imageService.issueUrls(disclosureId).stream()
                    .map(ImageUrl::signedUrl)
                    .toList();
        } catch (RuntimeException e) {
            log.warn("AI 뉴스 생성 준비 실패: disclosureId={}", disclosureId, e);
            return new NewsGenerationResult.Failed(e.getMessage());
        }

        // 02. 뉴스 생성 시도
        return newsGenerator.generate(new NewsSource(stockName, request.title(),
                request.body(), imageUrls, request.pastSummaries(), request.forced()));
    }

    /**
     * 기사에서 공시 주체를 부를 종목 이름. 리그 시작 후에는 종목 이름을 바꿀 수 없어 공시 시점의 이름과 같다.
     */
    private String stockName(long leagueId, long stockId) {
        return stockQueryService.findAllByLeagueId(leagueId).stream()
                .filter(stock -> stock.stockId() == stockId)
                .map(LeagueStock::name)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "공시한 종목을 찾을 수 없음: stockId=" + stockId));
    }

    /**
     * 생성 결과를 저장한다. 발행이면 리그 락을 먼저 잡아 같은 트랜잭션에서 주가까지 반영하고, 그사이 종료된 리그면
     * 발행하지 않고 실패로 남긴다.
     */
    private void complete(long leagueId, long disclosureId, NewsGenerationResult generated) {
        LeagueMoment moment = generated instanceof NewsGenerationResult.Generated
                ? newsPublisher.begin(leagueId).orElse(null) : null;
        NewsGenerationResult result =
                generated instanceof NewsGenerationResult.Generated && moment == null
                        ? new NewsGenerationResult.Failed(NewsPublisher.LEAGUE_NOT_STARTED)
                        : generated;
        News news = newsRepository.findByDisclosureId(disclosureId).orElseThrow();
        news.complete(result, moment == null ? LocalDateTime.now(clock) : moment.at());
        if (moment != null) {
            newsPublisher.applyPrice(news, moment);
        }
        Disclosure disclosure = disclosureRepository.findById(disclosureId).orElseThrow();
        NewsGenerationOutcome outcome = switch (result) {
            case NewsGenerationResult.Generated published -> {
                // 같은 종목의 다음 뉴스 생성에 과거 맥락으로 쓴다
                disclosure.recordAiSummary(published.summary());
                log.info("AI 뉴스 발행: disclosureId={}, newsId={}, sentiment={}, "
                                + "sentimentPercent={}", disclosureId,
                        news.getId(), published.sentiment(), published.sentimentPercent());
                yield NewsGenerationOutcome.PUBLISHED;
            }
            case NewsGenerationResult.Skipped skipped -> {
                disclosure.recordAiSkipReason(skipped.reason());
                log.info("AI 뉴스 미생성: disclosureId={}, reason={}", disclosureId,
                        skipped.reason());
                yield NewsGenerationOutcome.SKIPPED;
            }
            case NewsGenerationResult.Failed failed -> {
                log.warn("AI 뉴스 생성 실패, 수동 재시도 대상: disclosureId={}, reason={}",
                        disclosureId, failed.reason());
                yield NewsGenerationOutcome.FAILED;
            }
        };
        // 커밋 후 공시 작성자에게 결과를 알린다
        eventPublisher.publishEvent(new NewsGenerationCompleted(disclosure.getLeagueId(),
                news.getId(), disclosure.getAuthorPlayerId(), NewsGenerationType.DISCLOSURE,
                outcome));
    }

    /** AI에 넘길 공시 내용. */
    private record Request(long leagueId, long stockId, String title, String body,
                           List<String> pastSummaries, boolean forced) {
    }
}
