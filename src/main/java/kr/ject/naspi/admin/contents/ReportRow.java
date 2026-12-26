package kr.ject.naspi.admin.contents;

/**
 * 제보 뉴스의 원본 제보.
 *
 * @param id 제보 ID
 * @param reporterPlayerId 제보자 플레이어 ID
 * @param reporterMemberId 제보자 회원 ID (탈퇴 시 null)
 * @param reporterName 제보자 이름 (탈퇴 시 null)
 * @param body 제보 내용
 * @param tradingDay 거래일 (일차)
 * @param createdAt 제보 일시
 */
public record ReportRow(Long id, Long reporterPlayerId, Long reporterMemberId,
                        String reporterName, String body, Long tradingDay, String createdAt) {
}
