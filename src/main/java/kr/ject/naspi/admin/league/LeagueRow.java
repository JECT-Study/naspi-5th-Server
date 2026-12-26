package kr.ject.naspi.admin.league;

/**
 * 리그 목록·상세의 한 행.
 *
 * @param id 리그 ID
 * @param name 리그 이름
 * @param status 상태
 * @param inviteCode 초대 코드
 * @param hostName 방장 이름 (탈퇴 시 null)
 * @param listedCount 참여자(상장 완료) 수. 봇 제외
 * @param waitingCount 대기자(상장 전) 수. 봇 제외
 * @param createdAt 생성 일시
 * @param startedAt 시작 일시
 * @param endsAt 종료 예정 일시
 */
public record LeagueRow(Long id, String name, String status, String inviteCode, String hostName,
                        Long listedCount, Long waitingCount, String createdAt, String startedAt,
                        String endsAt) {
}
