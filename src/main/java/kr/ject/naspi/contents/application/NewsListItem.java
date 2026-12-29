package kr.ject.naspi.contents.application;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsType;

/**
 * 뉴스 목록의 발행된 뉴스 1건. 원본 공시는 상세({@link NewsDetail})에만 있다.
 *
 * @param newsId 뉴스 ID
 * @param stockId 종목 ID
 * @param stockName 종목 이름
 * @param stockColor 종목 프로필 색 번호 (1~10). 색 배정 전에 상장된 기존 종목이면 {@code null}
 * @param newsType 뉴스 유형 (공시 기반 DISCLOSURE, 사용자 제보 기반 REPORT)
 * @param title 제목
 * @param body 본문
 * @param sentiment 호재(POSITIVE)·악재(NEGATIVE)
 * @param sentimentPercent 호재·악재 강도 (0~100%). 강도를 판단하기 전에 발행된 뉴스면 null
 * @param tradingDay 원본 공시·제보를 작성한 거래일 번호 (1~7)
 * @param createdAt 뉴스 생성을 요청한 일시 (원본 공시·제보 작성 일시, KST)
 * @param publishedAt 발행 일시 (KST)
 * @param reporterPlayerId 제보자 플레이어 ID. 공시 기반 뉴스면 null
 * @param reporterName 제보자 이름 (탈퇴한 제보자는 "탈퇴한 사용자"). 공시 기반 뉴스면 null
 * @param mine 조회한 플레이어가 제보자인지 (삭제 버튼 표시용). 공시 기반 뉴스면 항상 false
 * @param images 제보 첨부 이미지 서명 URL (첨부 순서). 공시 기반 뉴스이거나 이미지가 없으면 빈 목록
 * @param comments 댓글 수와 가장 먼저 등록된 댓글
 */
public record NewsListItem(long newsId, long stockId, String stockName, Integer stockColor,
                           NewsType newsType,
                           String title, String body,
                           NewsSentiment sentiment, Integer sentimentPercent, int tradingDay,
                           LocalDateTime createdAt,
                           LocalDateTime publishedAt, Long reporterPlayerId,
                           String reporterName, boolean mine,
                           List<ImageUrl> images, CommentPreview comments)
        implements FeedItem {

    @Override
    public FeedItemType type() {
        return FeedItemType.NEWS;
    }
}
