package kr.ject.naspi.admin.league;

/**
 * 리그 상세의 플레이어 한 행.
 *
 * @param id 플레이어 ID
 * @param type 유형 (NORMAL, BOT)
 * @param memberId 회원 ID (봇·탈퇴 회원은 null)
 * @param memberName 회원 이름
 * @param stockName 상장 종목 이름
 * @param listed 상장 완료 여부
 * @param joinedAt 입장 일시
 * @param listedAt 상장 일시
 * @param withdrawnAt 회원 탈퇴 일시
 */
public record PlayerRow(Long id, String type, Long memberId, String memberName, String stockName,
                        boolean listed, String joinedAt, String listedAt, String withdrawnAt) {
}
