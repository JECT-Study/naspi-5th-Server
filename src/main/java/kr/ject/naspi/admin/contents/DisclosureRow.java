package kr.ject.naspi.admin.contents;

/**
 * 공시 목록의 한 행.
 *
 * @param id 공시 ID
 * @param leagueId 리그 ID
 * @param leagueName 리그 이름
 * @param stockName 종목 이름
 * @param authorName 작성자 이름 (탈퇴 시 null)
 * @param title 제목
 * @param body 본문
 * @param status 상태
 * @param tradingDay 거래일 (일차)
 * @param aiSummary AI 요약
 * @param aiSkipReason AI 뉴스 생략 사유
 * @param createdAt 작성 일시
 */
public record DisclosureRow(Long id, Long leagueId, String leagueName, String stockName,
                            String authorName, String title, String body, String status,
                            Long tradingDay, String aiSummary, String aiSkipReason,
                            String createdAt) {
}
