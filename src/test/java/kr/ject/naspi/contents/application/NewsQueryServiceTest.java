package kr.ject.naspi.contents.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import kr.ject.naspi.contents.domain.CommentContent;
import kr.ject.naspi.contents.domain.Disclosure;
import kr.ject.naspi.contents.domain.DisclosureBody;
import kr.ject.naspi.contents.domain.DisclosureTitle;
import kr.ject.naspi.contents.domain.ImageFormat;
import kr.ject.naspi.contents.domain.ImageStorage;
import kr.ject.naspi.contents.domain.News;
import kr.ject.naspi.contents.domain.NewsComment;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsType;
import kr.ject.naspi.contents.domain.Report;
import kr.ject.naspi.contents.domain.ReportBody;
import kr.ject.naspi.contents.domain.ReportImage;
import kr.ject.naspi.contents.domain.ReportNewsGenerationResult;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

@ActiveProfiles("test")
@DataJpaTest
@Import({NewsQueryService.class, NewsCommentService.class, ImageService.class,
        NewsQueryServiceTest.Config.class})
class NewsQueryServiceTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 10, 0);
    private static final LocalDateTime PUBLISHED_AT = NOW.plusMinutes(1);
    private static final long LEAGUE_ID = 3L;
    private static final long OTHER_LEAGUE_ID = 4L;
    private static final long STOCK_ID = 11L;
    private static final long OTHER_STOCK_ID = 12L;
    private static final long VIEWER_MEMBER_ID = 8L;
    private static final long OUTSIDER_MEMBER_ID = 9L;
    private static final long VIEWER_PLAYER_ID = 80L;
    private static final long OTHER_REPORTER_PLAYER_ID = 81L;

    @Autowired
    private NewsQueryService queryService;

    @Autowired
    private NewsCommentService commentService;

    @Autowired
    private TestEntityManager entityManager;

    @MockitoBean
    private LeagueQueryService leagueQueryService;

    @MockitoBean
    private StockQueryService stockQueryService;

    @MockitoBean
    private ImageStorage imageStorage;

    @BeforeEach
    void setUp() {
        given(stockQueryService.findAllByLeagueId(LEAGUE_ID)).willReturn(List.of(
                new LeagueStock(STOCK_ID, "종목A", "소개", 1, 70L, null),
                new LeagueStock(OTHER_STOCK_ID, "종목B", "소개", 2, 71L, null)));
        given(leagueQueryService.requireAccessiblePlayer(VIEWER_MEMBER_ID, LEAGUE_ID))
                .willReturn(VIEWER_PLAYER_ID);
        given(leagueQueryService.getPlayerNames(eq(LEAGUE_ID), any())).willReturn(
                Map.of(VIEWER_PLAYER_ID, "철수", OTHER_REPORTER_PLAYER_ID, "탈퇴한 사용자"));
        given(leagueQueryService.requireAccessiblePlayer(OUTSIDER_MEMBER_ID, LEAGUE_ID))
                .willThrow(new NaspiBizException(ErrorCode.FORBIDDEN));
        given(imageStorage.signedUrl(anyString(), any()))
                .willAnswer(invocation -> "https://signed/" + invocation.getArgument(0));
    }

    @Test
    @DisplayName("종목별 뉴스를 최신순으로 커서 페이징하고 호재/악재를 함께 준다")
    void cursorPaging() {
        long first = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long second = published(LEAGUE_ID, STOCK_ID, NewsSentiment.NEGATIVE);
        long third = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);

        NewsPage page1 = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 2);
        assertThat(page1.items()).extracting(NewsListItem::newsId).containsExactly(third, second);
        assertThat(page1.items()).extracting(NewsListItem::sentiment)
                .containsExactly(NewsSentiment.POSITIVE, NewsSentiment.NEGATIVE);
        assertThat(page1.items()).extracting(NewsListItem::stockName)
                .containsOnly("종목A");
        assertThat(page1.items()).extracting(NewsListItem::stockColor)
                .containsOnly(1);
        assertThat(page1.items()).extracting(NewsListItem::newsType)
                .containsOnly(NewsType.DISCLOSURE);
        assertThat(page1.nextCursor()).isNotNull();

        NewsPage page2 = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID,
                page1.nextCursor(), 2);
        assertThat(page2.items()).extracting(NewsListItem::newsId).containsExactly(first);
        assertThat(page2.nextCursor()).isNull();
    }

    @Test
    @DisplayName("종목별 뉴스 목록은 생성 순서가 아니라 발행 일시 최신순이고, 커서로 이어 받아도 빠지거나 겹치지 않는다")
    void publishedOrder() {
        // 먼저 생성된 뉴스가 재생성 등으로 더 늦게 발행됐다
        long latePublished = publishedAt(PUBLISHED_AT.plusMinutes(30));
        long early = publishedAt(PUBLISHED_AT);
        long middle = publishedAt(PUBLISHED_AT.plusMinutes(10));

        NewsPage page1 = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 2);
        assertThat(page1.items()).extracting(NewsListItem::newsId)
                .containsExactly(latePublished, middle);
        assertThat(page1.nextCursor()).isNotNull();

        NewsPage page2 = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID,
                page1.nextCursor(), 2);
        assertThat(page2.items()).extracting(NewsListItem::newsId).containsExactly(early);
        assertThat(page2.nextCursor()).isNull();
    }

    @Test
    @DisplayName("형식이 올바르지 않거나 공시 커서를 보내면 거절한다")
    void invalidCursor() {
        String disclosureCursor = new ContentCursor(NOW, FeedItemType.DISCLOSURE, 1L).encode();

        for (String cursor : new String[] {"not-a-cursor", "30", disclosureCursor}) {
            assertBiz(() -> queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID,
                    cursor, 20), ErrorCode.INVALID_INPUT);
        }
    }

    @Test
    @DisplayName("발행된 뉴스만 목록·상세에 보인다")
    void onlyPublished() {
        long published = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long pending = news(LEAGUE_ID, STOCK_ID, null);
        long skipped = news(LEAGUE_ID, STOCK_ID, new NewsGenerationResult.Skipped("없음"));
        long failed = news(LEAGUE_ID, STOCK_ID, new NewsGenerationResult.Failed("오류"));

        assertThat(queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20)
                .items()).extracting(NewsListItem::newsId).containsExactly(published);
        for (long id : new long[] {pending, skipped, failed}) {
            assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                    ErrorCode.NEWS_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("다른 종목·리그의 뉴스는 보이지 않는다")
    void otherStockOrLeague() {
        long otherStock = published(LEAGUE_ID, OTHER_STOCK_ID, NewsSentiment.POSITIVE);
        long otherLeague = published(OTHER_LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);

        assertThat(queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20)
                .items()).isEmpty();
        assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, otherStock),
                ErrorCode.NEWS_NOT_FOUND);
        assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, otherLeague),
                ErrorCode.NEWS_NOT_FOUND);
        assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, 999_999L),
                ErrorCode.NEWS_NOT_FOUND);
    }

    @Test
    @DisplayName("공시가 삭제돼도 이미 발행된 뉴스는 목록·상세에서 조회할 수 있고, 삭제된 공시 원문은 상세에 담지 않는다")
    void deletedDisclosure() {
        long id = published(LEAGUE_ID, STOCK_ID, NewsSentiment.NEGATIVE);
        Long disclosureId = entityManager.find(News.class, id).getDisclosureId();
        entityManager.find(Disclosure.class, disclosureId).delete(70L);
        entityManager.flush();

        assertThat(queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20)
                .items()).extracting(NewsListItem::newsId).containsExactly(id);
        NewsDetail detail = queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id);
        assertThat(detail.newsId()).isEqualTo(id);
        assertThat(detail.disclosure()).isNull();
    }

    @Test
    @DisplayName("공시 없이 만든 뉴스는 상세의 원본 공시가 비어 있다")
    void newsWithoutDisclosure() {
        Disclosure source = entityManager.persistAndFlush(Disclosure.publish(LEAGUE_ID,
                STOCK_ID, 70L, DisclosureTitle.of("공시"), DisclosureBody.of("본문"), 2, NOW));
        News news = News.requestFrom(source, NOW, false);
        ReflectionTestUtils.setField(news, "disclosureId", null);
        news.complete(new NewsGenerationResult.Generated("뉴스 제목", "뉴스 본문",
                NewsSentiment.POSITIVE, 80, "요약"), PUBLISHED_AT);
        long id = entityManager.persistAndFlush(news).getId();

        assertThat(queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id).disclosure())
                .isNull();
    }

    @Test
    @DisplayName("뉴스 상세는 목록 항목의 필드(종목 이름, 제목, 본문, 호재/악재, 거래일·작성·발행 일시, 댓글 수)에 댓글 전체와 원본 공시를 더해 준다")
    void detail() {
        long id = published(LEAGUE_ID, STOCK_ID, NewsSentiment.NEGATIVE);
        long disclosureId = entityManager.find(News.class, id).getDisclosureId();
        long commentId = comment(id, VIEWER_PLAYER_ID, "댓글");

        NewsDetail detail = queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id);

        assertThat(detail).usingRecursiveComparison().ignoringFields("comments")
                .isEqualTo(new NewsDetail(id, STOCK_ID, "종목A", NewsType.DISCLOSURE, "뉴스 제목",
                        "뉴스 본문", NewsSentiment.NEGATIVE, 80, 2, NOW, PUBLISHED_AT, null, null,
                        false, List.of(), null,
                        new NewsDisclosure(disclosureId, "공시", "본문", NOW)));
        assertThat(detail.comments()).extracting(CommentItem::commentId)
                .containsExactly(commentId);
        assertThat(detail.comments().get(0).mine()).isTrue();
    }

    @Test
    @DisplayName("뉴스 목록은 뉴스마다 댓글 수와 가장 먼저 등록된 댓글을 함께 준다")
    void listWithComments() {
        long withComments = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long withoutComments = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        final long first = comment(withComments, VIEWER_PLAYER_ID, "처음");
        comment(withComments, 70L, "나중");

        NewsPage page = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20);

        assertThat(page.items()).extracting(NewsListItem::newsId)
                .containsExactly(withoutComments, withComments);
        assertThat(page.items().get(0).comments()).isEqualTo(new CommentPreview(0, null));
        assertThat(page.items().get(1).comments().commentCount()).isEqualTo(2);
        assertThat(page.items().get(1).comments().previewComment().commentId()).isEqualTo(first);
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 뉴스를 볼 수 없다")
    void outsider() {
        long id = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);

        assertBiz(() -> queryService.findByStock(OUTSIDER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null,
                20), ErrorCode.FORBIDDEN);
        assertBiz(() -> queryService.getDetail(OUTSIDER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("종료된 리그의 기록(뉴스)은 조회할 수 없다")
    void endedLeagueBlocked() {
        long id = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        given(leagueQueryService.requireAccessiblePlayer(VIEWER_MEMBER_ID, LEAGUE_ID))
                .willThrow(new NaspiBizException(ErrorCode.LEAGUE_ALREADY_ENDED));

        assertBiz(() -> queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null,
                20), ErrorCode.LEAGUE_ALREADY_ENDED);
        assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    @Test
    @DisplayName("발행된 제보 뉴스는 종목별 뉴스 목록에 공시 뉴스와 함께 최신순으로 표시된다")
    void reportNewsInList() {
        long disclosureNews = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long reportNews = reportNews(LEAGUE_ID, STOCK_ID,
                new ReportNewsGenerationResult.Generated("종목A, 소식", "본문",
                        NewsSentiment.NEGATIVE, 80), PUBLISHED_AT.plusMinutes(5));

        NewsPage page = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20);

        assertThat(page.items()).extracting(NewsListItem::newsId, NewsListItem::newsType)
                .containsExactly(tuple(reportNews, NewsType.REPORT),
                        tuple(disclosureNews, NewsType.DISCLOSURE));
    }

    @Test
    @DisplayName("제보 뉴스 상세의 원본 공시는 null이다")
    void reportNewsDetail() {
        long id = reportNews(LEAGUE_ID, STOCK_ID,
                new ReportNewsGenerationResult.Generated("종목A, 소식", "본문",
                        NewsSentiment.POSITIVE, 80), PUBLISHED_AT);

        NewsDetail detail = queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id);

        assertThat(detail.newsType()).isEqualTo(NewsType.REPORT);
        assertThat(detail.title()).isEqualTo("종목A, 소식");
        assertThat(detail.disclosure()).isNull();
    }

    @Test
    @DisplayName("제보 뉴스는 제보자(탈퇴하면 탈퇴한 사용자)와 내가 제보한 뉴스인지를 주고, 공시 뉴스는 제보자 없이 false로 준다")
    void reporterAndMine() {
        long disclosureNews = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long mine = reportNews(LEAGUE_ID, STOCK_ID, new ReportNewsGenerationResult.Generated(
                "종목A, 내 소식", "본문", NewsSentiment.POSITIVE, 80), PUBLISHED_AT);
        Report othersReport = entityManager.persistAndFlush(Report.submit(LEAGUE_ID, STOCK_ID,
                OTHER_REPORTER_PLAYER_ID, ReportBody.of("제보"), 2, NOW));
        News othersNews = entityManager.persistAndFlush(News.requestFromReport(othersReport, NOW,
                false));
        othersNews.complete(new ReportNewsGenerationResult.Generated("종목A, 남 소식",
                "본문", NewsSentiment.NEGATIVE, 80), PUBLISHED_AT);
        entityManager.flush();

        NewsPage page = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20);

        assertThat(page.items())
                .extracting(NewsListItem::newsId, NewsListItem::reporterPlayerId,
                        NewsListItem::reporterName, NewsListItem::mine)
                .containsExactlyInAnyOrder(tuple(disclosureNews, null, null, false),
                        tuple(mine, VIEWER_PLAYER_ID, "철수", true),
                        tuple(othersNews.getId(), OTHER_REPORTER_PLAYER_ID, "탈퇴한 사용자",
                                false));
        NewsDetail mineDetail = queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID,
                mine);
        assertThat(mineDetail.reporterPlayerId()).isEqualTo(VIEWER_PLAYER_ID);
        assertThat(mineDetail.reporterName()).isEqualTo("철수");
        assertThat(mineDetail.mine()).isTrue();
        NewsDetail othersDetail = queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID,
                othersNews.getId());
        assertThat(othersDetail.reporterPlayerId()).isEqualTo(OTHER_REPORTER_PLAYER_ID);
        assertThat(othersDetail.reporterName()).isEqualTo("탈퇴한 사용자");
        assertThat(othersDetail.mine()).isFalse();
    }

    @Test
    @DisplayName("생성 중·미생성·실패한 제보 뉴스는 보이지 않는다")
    void reportNewsNotPublishedHidden() {
        long pending = reportNews(LEAGUE_ID, STOCK_ID, null, null);
        long skipped = reportNews(LEAGUE_ID, STOCK_ID,
                new ReportNewsGenerationResult.Skipped(), PUBLISHED_AT);
        long failed = reportNews(LEAGUE_ID, STOCK_ID,
                new ReportNewsGenerationResult.Failed("x"), PUBLISHED_AT);

        assertThat(queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20)
                .items()).isEmpty();
        for (long id : new long[] {pending, skipped, failed}) {
            assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                    ErrorCode.NEWS_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("제보자가 삭제한 제보 뉴스와 그 댓글은 목록·상세·댓글에서 조회되지 않는다")
    void deletedReportNewsHidden() {
        long id = reportNews(LEAGUE_ID, STOCK_ID, new ReportNewsGenerationResult.Generated(
                "종목A, 소식", "본문", NewsSentiment.POSITIVE, 80), PUBLISHED_AT);
        comment(id, VIEWER_PLAYER_ID, "댓글");
        entityManager.find(News.class, id).delete(VIEWER_PLAYER_ID, VIEWER_PLAYER_ID);
        entityManager.flush();

        assertThat(queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20)
                .items()).isEmpty();
        assertBiz(() -> queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                ErrorCode.NEWS_NOT_FOUND);
        assertBiz(() -> commentService.findByTarget(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, id),
                ErrorCode.NEWS_NOT_FOUND);
    }

    @Test
    @DisplayName("제보 뉴스는 제보 첨부 이미지를 첨부 순서대로 목록·상세에 함께 주고, 공시 뉴스와 이미지 없는 제보 뉴스는 빈 목록이다")
    void reportNewsImages() {
        long disclosureNews = published(LEAGUE_ID, STOCK_ID, NewsSentiment.POSITIVE);
        long withImages = reportNews(LEAGUE_ID, STOCK_ID, new ReportNewsGenerationResult.Generated(
                "종목A, 사진 소식", "본문", NewsSentiment.POSITIVE, 80), PUBLISHED_AT);
        long reportId = entityManager.find(News.class, withImages).getReportId();
        reportImage(reportId, 1, "k-second");
        reportImage(reportId, 0, "k-first");
        long withoutImages = reportNews(LEAGUE_ID, STOCK_ID,
                new ReportNewsGenerationResult.Generated("종목A, 글 소식", "본문",
                        NewsSentiment.POSITIVE, 80), PUBLISHED_AT);

        NewsPage page = queryService.findByStock(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, null, 20);

        assertThat(page.items()).extracting(NewsListItem::newsId,
                        item -> item.images().stream().map(ImageUrl::signedUrl).toList())
                .containsExactlyInAnyOrder(tuple(disclosureNews, List.of()),
                        tuple(withImages, List.of("https://signed/k-first",
                                "https://signed/k-second")),
                        tuple(withoutImages, List.of()));
        assertThat(queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, withImages)
                .images()).extracting(ImageUrl::signedUrl, ImageUrl::expiresAt)
                .containsExactly(tuple("https://signed/k-first", NOW.plusMinutes(5)),
                        tuple("https://signed/k-second", NOW.plusMinutes(5)));
        assertThat(queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, withoutImages)
                .images()).isEmpty();
        assertThat(queryService.getDetail(VIEWER_MEMBER_ID, LEAGUE_ID, STOCK_ID, disclosureNews)
                .images()).isEmpty();
    }

    private void reportImage(long reportId, int sortOrder, String objectKey) {
        entityManager.persistAndFlush(ReportImage.attach(LEAGUE_ID, reportId, sortOrder,
                objectKey, "a.png", ImageFormat.PNG, 9, NOW));
    }

    /** 제보와 제보 뉴스를 만든다. result가 null이면 생성 중(PENDING)으로 둔다. */
    private long reportNews(long leagueId, long stockId, ReportNewsGenerationResult result,
                            LocalDateTime publishedAt) {
        Report report = entityManager.persistAndFlush(Report.submit(leagueId, stockId, 80L,
                ReportBody.of("제보"), 2, NOW));
        News news = entityManager.persistAndFlush(News.requestFromReport(report, NOW, false));
        if (result != null) {
            news.complete(result, publishedAt);
            entityManager.flush();
        }
        return news.getId();
    }

    private long published(long leagueId, long stockId, NewsSentiment sentiment) {
        return news(leagueId, stockId, new NewsGenerationResult.Generated("뉴스 제목", "뉴스 본문",
                sentiment, 80, "요약"));
    }

    /** 종목에 발행 일시를 지정한 뉴스를 만든다. */
    private long publishedAt(LocalDateTime publishedAt) {
        Disclosure disclosure = entityManager.persistAndFlush(Disclosure.publish(LEAGUE_ID,
                STOCK_ID, 70L, DisclosureTitle.of("공시"), DisclosureBody.of("본문"), 2, NOW));
        News news = News.requestFrom(disclosure, NOW, false);
        news.complete(new NewsGenerationResult.Generated("뉴스 제목", "뉴스 본문",
                NewsSentiment.POSITIVE, 80, "요약"), publishedAt);
        return entityManager.persistAndFlush(news).getId();
    }

    /** 공시와 뉴스를 만든다. result가 null이면 생성 중(PENDING)으로 둔다. */
    private long news(long leagueId, long stockId, NewsGenerationResult result) {
        Disclosure disclosure = entityManager.persistAndFlush(Disclosure.publish(leagueId,
                stockId, 70L, DisclosureTitle.of("공시"), DisclosureBody.of("본문"), 2, NOW));
        News news = entityManager.persistAndFlush(News.requestFrom(disclosure, NOW, false));
        if (result != null) {
            news.complete(result, PUBLISHED_AT);
            entityManager.flush();
        }
        return news.getId();
    }

    private long comment(long newsId, long playerId, String content) {
        News news = entityManager.find(News.class, newsId);
        return entityManager.persistAndFlush(NewsComment.write(news, playerId,
                CommentContent.of(content), NOW)).getId();
    }

    private static void assertBiz(Runnable call, ErrorCode errorCode) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(NaspiBizException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(errorCode));
    }

    @TestConfiguration
    static class Config {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW.atZone(KST).toInstant(), KST);
        }
    }
}
