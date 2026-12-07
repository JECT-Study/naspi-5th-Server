package kr.ject.naspi.admin.member;

/**
 * 회원 상세의 참여 리그 한 행.
 *
 * @param leagueId 리그 ID
 * @param leagueName 리그 이름
 * @param leagueStatus 리그 상태
 * @param playerId 플레이어 ID
 * @param listed 상장 완료 여부
 * @param joinedAt 입장 일시
 */
public record MemberLeagueRow(Long leagueId, String leagueName, String leagueStatus,
                              Long playerId, boolean listed, String joinedAt) {
}
