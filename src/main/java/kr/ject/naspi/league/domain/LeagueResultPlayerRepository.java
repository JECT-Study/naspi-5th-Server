package kr.ject.naspi.league.domain;

import java.util.List;

/**
 * 리그 결과 참여자 결과 저장소. 구현은 infra의 {@code LeagueResultPlayerJpaRepository}가 맡는다.
 */
public interface LeagueResultPlayerRepository {

    /**
     * 참여자 결과를 저장한다.
     *
     * @param player 참여자 결과
     * @return 저장된 참여자 결과 (ID 발급됨)
     */
    LeagueResultPlayer save(LeagueResultPlayer player);

    /**
     * 리그 결과의 참여자 결과를 모두 조회한다.
     *
     * @param leagueResultId 리그 결과 ID
     * @return 참여자 결과 목록 (순서 보장 없음)
     */
    List<LeagueResultPlayer> findAllByLeagueResultId(Long leagueResultId);
}
