package kr.ject.naspi.member.application;

/**
 * 회원 정보.
 *
 * @param name 이름
 * @param tutorialCompleted 튜토리얼 완료 여부
 */
public record MemberProfile(String name, boolean tutorialCompleted) {
}
