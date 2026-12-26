package kr.ject.naspi.admin.member;

/**
 * 회원 목록·상세의 한 행. 이름 외의 개인정보(카카오 ID 등)는 담지 않는다.
 *
 * @param id 회원 ID
 * @param name 이름
 * @param joinedAt 가입 일시
 * @param leagueCount 참여(대기 포함)한 리그 수
 */
public record MemberRow(Long id, String name, String joinedAt, Long leagueCount) {
}
