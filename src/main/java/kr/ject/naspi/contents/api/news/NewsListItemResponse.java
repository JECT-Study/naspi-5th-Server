package kr.ject.naspi.contents.api.news;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.contents.api.comment.CommentResponse;
import kr.ject.naspi.contents.api.feed.FeedItemResponse;
import kr.ject.naspi.contents.application.FeedItemType;
import kr.ject.naspi.contents.application.NewsListItem;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsType;

/**
 * 뉴스 목록의 뉴스 1건. 종목별 뉴스 목록과 통합 피드가 같이 쓴다. 원본 공시는 상세에만 있다.
 *
 * @param type 항목 종류. 항상 {@code NEWS}
 * @param newsId 뉴스 ID
 * @param stockId 종목 ID
 * @param stockName 종목 이름
 * @param stockColor 종목 프로필 색 번호 (1~10). 번호와 색의 매핑은 프론트가 맡는다. 색 배정 전에 상장된
 *     기존 종목이면 null
 * @param newsType 뉴스 유형. 공시 기반 {@code DISCLOSURE}, 사용자 제보 기반 {@code REPORT}
 * @param title 제목
 * @param body 본문
 * @param sentiment 호재(POSITIVE)·악재(NEGATIVE)
 * @param sentimentPercent 호재·악재 강도 (0~100%). 강도를 판단하기 전에 발행된 뉴스면 null
 * @param tradingDay 원본 공시를 작성한 거래일 번호 (1~7)
 * @param createdAt 뉴스 생성 요청 일시 (KST)
 * @param publishedAt 발행 일시 (KST)
 * @param reporterPlayerId 제보자 플레이어 ID. 공시 기반 뉴스면 null
 * @param reporterName 제보자 이름 (탈퇴한 제보자는 "탈퇴한 사용자"). 공시 기반 뉴스면 null
 * @param mine 내가 제보한 뉴스인지 (삭제 버튼 표시용). 공시 기반 뉴스면 항상 false
 * @param images 제보 첨부 이미지 (첨부 순서). 공시 기반 뉴스이거나 이미지가 없으면 빈 목록
 * @param commentCount 댓글 수
 * @param previewComment 미리보기 댓글 (가장 먼저 등록된 댓글). 없으면 null
 */
public record NewsListItemResponse(FeedItemType type, long newsId, long stockId,
                                   String stockName, Integer stockColor, NewsType newsType,
                                   String title,
                                   String body, NewsSentiment sentiment,
                                   Integer sentimentPercent, int tradingDay,
                                   LocalDateTime createdAt, LocalDateTime publishedAt,
                                   Long reporterPlayerId, String reporterName, boolean mine,
                                   List<NewsImageResponse> images, long commentCount,
                                   CommentResponse previewComment)
        implements FeedItemResponse {

    /**
     * 뉴스 목록 항목을 응답으로 바꾼다.
     *
     * @param item 뉴스 목록 항목
     * @return 응답
     */
    public static NewsListItemResponse from(NewsListItem item) {
        return new NewsListItemResponse(item.type(), item.newsId(), item.stockId(),
                item.stockName(), item.stockColor(), item.newsType(), item.title(), item.body(),
                item.sentiment(), item.sentimentPercent(), item.tradingDay(), item.createdAt(),
                item.publishedAt(), item.reporterPlayerId(), item.reporterName(), item.mine(),
                item.images().stream().map(NewsImageResponse::from).toList(),
                item.comments().commentCount(),
                CommentResponse.from(item.comments().previewComment()));
    }
}
