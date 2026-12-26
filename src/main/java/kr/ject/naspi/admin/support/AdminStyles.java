package kr.ject.naspi.admin.support;

import static java.util.Map.entry;

import java.util.Map;
import kr.ject.naspi.admin.AdminProfiles;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 화면의 상태 값을 Bulma 태그 색으로 바꾼다. 템플릿에서 {@code ${@adminStyles.tag(값)}}으로 쓴다.
 */
@Component("adminStyles")
@Profile(AdminProfiles.ENABLED)
public class AdminStyles {

    private static final String DEFAULT_TAG = "is-light";

    private static final Map<String, String> TAGS = Map.ofEntries(
            entry("WAITING", "is-info"),
            entry("STARTED", "is-success"),
            entry("ENDED", "is-dark"),
            entry("EXPIRED", "is-warning"),
            entry("DELETED", "is-danger"),
            entry("PUBLISHED", "is-success"),
            entry("PENDING", "is-info"),
            entry("SKIPPED", "is-warning"),
            entry("FAILED", "is-danger"),
            entry("ERROR", "is-danger"),
            entry("GENERATED", "is-success"),
            entry("POSITIVE", "is-success"),
            entry("NEGATIVE", "is-danger"),
            entry("DISCLOSURE", "is-link"),
            entry("REPORT", "is-primary"),
            entry("BOT", "is-warning"));

    /**
     * 상태 값에 맞는 태그 색 class를 돌려준다.
     *
     * @param value 상태 값 (enum 이름)
     * @return Bulma 색 class. 정해지지 않은 값이면 {@code is-light}
     */
    public String tag(Object value) {
        return value == null ? DEFAULT_TAG : TAGS.getOrDefault(value.toString(), DEFAULT_TAG);
    }
}
