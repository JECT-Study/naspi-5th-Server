package kr.ject.naspi.contents.application;

import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsType;

/**
 * 발행된 뉴스 상세. 목록 항목({@link NewsListItem})과 같은 필드에서 가장 먼저 등록된 댓글 대신 댓글 전체를 주고,
 * 원본 공시가 더해진다.
 *
 * @param newsId 뉴스 ID
 * @param stockId 종목 ID
 * @param stockName 종목 이름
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
 * @param comments 댓글 전체 (오래된 순). 댓글이 없으면 빈 목록
 * @param disclosure 원본 공시. 제보 뉴스(공시 없이 만든 뉴스)이거나 공시가 삭제됐으면 null
 */
public record NewsDetail(long newsId, long stockId, String stockName, NewsType newsType,
                         String title, String body, NewsSentiment sentiment,
                         Integer sentimentPercent, int tradingDay,
                         LocalDateTime createdAt, LocalDateTime publishedAt,
                         Long reporterPlayerId, String reporterName, boolean mine,
                         List<ImageUrl> images, List<CommentItem> comments,
                         NewsDisclosure disclosure) {
}
