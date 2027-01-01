package kr.ject.naspi.member.api.profile;

import io.swagger.v3.oas.annotations.media.Schema;
import kr.ject.naspi.member.application.MemberProfile;

/**
 * 회원 정보.
 *
 * @param name 이름
 * @param tutorialCompleted 튜토리얼 완료 여부
 */
public record MemberProfileResponse(
        @Schema(description = "이름", example = "김철수") String name,
        @Schema(description = "튜토리얼 완료 여부", example = "false") boolean tutorialCompleted) {

    static MemberProfileResponse from(MemberProfile profile) {
        return new MemberProfileResponse(profile.name(), profile.tutorialCompleted());
    }
}
