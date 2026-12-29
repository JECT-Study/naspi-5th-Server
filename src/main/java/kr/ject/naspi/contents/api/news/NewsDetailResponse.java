package kr.ject.naspi.contents.api.news;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.contents.api.comment.CommentResponse;
import kr.ject.naspi.contents.application.NewsDetail;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsType;

/**
 * 뉴스 상세 응답. 목록 항목과 같은 필드에서 가장 먼저 등록된 댓글 대신 댓글 전체를 주고, 원본 공시가 더해진다.
 *
 * @param newsId 뉴스 ID
 * @param stockId 종목 ID
 * @param stockName 종목 이름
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
 * @param comments 댓글 전체 (오래된 순). 댓글이 없으면 빈 목록
 * @param disclosure 원본 공시. 공시 없이 만든 뉴스이거나 공시가 삭제됐으면 null
 */
record NewsDetailResponse(long newsId, long stockId, String stockName, NewsType newsType,
                          String title, String body, NewsSentiment sentiment,
                          Integer sentimentPercent, int tradingDay,
                          LocalDateTime createdAt, LocalDateTime publishedAt,
                          Long reporterPlayerId, String reporterName, boolean mine,
                          List<NewsImageResponse> images, long commentCount,
                          List<CommentResponse> comments, NewsDisclosureResponse disclosure) {

    static NewsDetailResponse from(NewsDetail detail) {
        return new NewsDetailResponse(detail.newsId(), detail.stockId(), detail.stockName(),
                detail.newsType(), detail.title(), detail.body(), detail.sentiment(),
                detail.sentimentPercent(), detail.tradingDay(), detail.createdAt(),
                detail.publishedAt(), detail.reporterPlayerId(), detail.reporterName(),
                detail.mine(),
                detail.images().stream().map(NewsImageResponse::from).toList(),
                detail.comments().size(),
                detail.comments().stream().map(CommentResponse::from).toList(),
                NewsDisclosureResponse.from(detail.disclosure()));
    }
}
