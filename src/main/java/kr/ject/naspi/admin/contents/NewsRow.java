package kr.ject.naspi.admin.contents;

/**
 * 뉴스 목록의 한 행.
 *
 * @param id 뉴스 ID
 * @param leagueId 리그 ID
 * @param leagueName 리그 이름
 * @param stockName 종목 이름
 * @param type 유형
 * @param sentiment 호재·악재
 * @param sentimentPercent 호재·악재 강도 (0~100%)
 * @param title 제목
 * @param body 본문
 * @param status 상태
 * @param tradingDay 거래일 (일차)
 * @param disclosureId 원본 공시 ID
 * @param reportId 원본 제보 ID
 * @param createdAt 생성 일시
 * @param publishedAt 게시 일시
 */
public record NewsRow(Long id, Long leagueId, String leagueName, String stockName, String type,
                      String sentiment, Long sentimentPercent, String title, String body,
                      String status,
                      Long tradingDay, Long disclosureId, Long reportId, String createdAt,
                      String publishedAt) {
}
