package kr.ject.naspi.admin.league;

/**
 * 리그 생성 화면에서 고를 수 있는 회원 한 행.
 *
 * @param id 회원 ID
 * @param name 이름
 * @param ongoingLeagueCount 참여 중인 리그 수 (대기실 + 진행 중)
 */
public record MemberOption(Long id, String name, Long ongoingLeagueCount) {
}
