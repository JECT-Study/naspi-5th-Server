package kr.ject.naspi.league.application;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * package-private인 {@code LeagueJoinLimit}를 다른 패키지의 테스트에서 직접 {@code @Import}할 수 없어서 둔다.
 */
@TestConfiguration
@Import({LeagueService.class, LeagueJoinLimit.class})
public class LeagueServiceTestConfig {
}
