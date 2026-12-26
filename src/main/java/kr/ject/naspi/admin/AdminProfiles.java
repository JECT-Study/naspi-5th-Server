package kr.ject.naspi.admin;

/**
 * 어드민이 켜지는 프로필. 운영(production)에서는 어드민 빈이 하나도 등록되지 않는다.
 */
public final class AdminProfiles {

    /** 어드민 빈에 붙이는 {@code @Profile} 식. 테스트는 화면·쿼리 검증을 위해 포함한다. */
    public static final String ENABLED = "(local | development | test) & !production";

    private AdminProfiles() {
    }
}
