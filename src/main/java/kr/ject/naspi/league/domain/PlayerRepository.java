package kr.ject.naspi.league.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 플레이어 저장소. 구현은 infra의 {@code PlayerJpaRepository}가 맡는다.
 */
public interface PlayerRepository {

    /**
     * 플레이어를 저장한다.
     *
     * @param player 플레이어
     * @return 저장된 플레이어 (ID 발급됨)
     */
    Player save(Player player);

    /**
     * 플레이어를 삭제한다. 대기실을 나간 플레이어는 다시 입장할 수 있도록 행을 지운다.
     *
     * @param player 플레이어
     */
    void delete(Player player);

    /**
     * 플레이어 ID로 플레이어를 찾는다.
     *
     * @param id 플레이어 ID
     * @return 플레이어, 없으면 빈 값
     */
    Optional<Player> findById(Long id);

    /**
     * 회원이 이미 리그에 입장했는지 확인한다.
     *
     * @param leagueId 리그 ID
     * @param memberId 회원 ID
     * @return 입장 여부
     */
    boolean existsByLeagueIdAndMemberId(Long leagueId, Long memberId);

    /**
     * 리그에 입장한 회원의 플레이어를 찾는다.
     *
     * @param leagueId 리그 ID
     * @param memberId 회원 ID
     * @return 플레이어, 입장하지 않았으면 빈 값
     */
    Optional<Player> findByLeagueIdAndMemberId(Long leagueId, Long memberId);

    /**
     * 리그에 입장한 플레이어(참여자 + 대기자) 수를 센다. 대기실에서만 호출한다. 봇은 시작 후 생기므로 포함되지 않는다.
     *
     * @param leagueId 리그 ID
     * @return 플레이어 수
     */
    long countByLeagueId(Long leagueId);

    /**
     * 리그에서 상장을 마친 참여자 수를 센다. 대기실에서만 호출한다. 봇은 시작 후 생기므로 포함되지 않는다.
     *
     * @param leagueId 리그 ID
     * @return 참여자 수
     */
    long countByLeagueIdAndListedTrue(Long leagueId);

    /**
     * 리그에 입장한 주어진 유형의 플레이어를 모두 찾는다. 한 리그는 최대 10명이라 한 번에 조회한다.
     * 사용자 대상 조회는 {@code NORMAL}을 명시해 유동성 봇이 섞이지 않게 한다.
     *
     * @param leagueId 리그 ID
     * @param type 플레이어 유형
     * @return 플레이어 목록
     */
    List<Player> findAllByLeagueIdAndType(Long leagueId, PlayerType type);

    /**
     * 리그의 주어진 유형 플레이어를 찾는다. 리그당 하나뿐인 유동성 봇을 찾을 때 쓴다.
     *
     * @param leagueId 리그 ID
     * @param type 플레이어 유형
     * @return 플레이어, 없으면 빈 값
     */
    Optional<Player> findByLeagueIdAndType(Long leagueId, PlayerType type);

    /**
     * 회원이 입장한 리그 중 주어진 상태인 리그 수를 센다.
     *
     * @param memberId 회원 ID
     * @param statuses 셀 리그 상태
     * @return 리그 수
     */
    long countLeaguesByMemberIdAndStatusIn(Long memberId, Collection<LeagueStatus> statuses);

    /**
     * 회원이 입장한 리그 중 주어진 상태인 리그의 ID를 찾는다.
     *
     * @param memberId 회원 ID
     * @param status 리그 상태
     * @return 리그 ID 목록
     */
    List<Long> findLeagueIdsByMemberIdAndLeagueStatus(Long memberId, LeagueStatus status);

    /**
     * 회원이 입장한 플레이어 중 주어진 상태의 리그에 속한 것을 모두 찾는다.
     *
     * @param memberId 회원 ID
     * @param leagueStatus 리그 상태
     * @return 플레이어 목록
     */
    List<Player> findAllByMemberIdAndLeagueStatus(Long memberId, LeagueStatus leagueStatus);

    /**
     * 회원이 입장한 플레이어 중 주어진 상태의 리그에 속한 것을 모두 찾는다.
     *
     * @param memberId 회원 ID
     * @param leagueStatuses 리그 상태 목록
     * @return 플레이어 목록
     */
    List<Player> findAllByMemberIdAndLeagueStatusIn(Long memberId,
            Collection<LeagueStatus> leagueStatuses);

    /**
     * 주어진 리그들에 입장한 주어진 유형의 플레이어를 모두 찾는다.
     *
     * @param leagueIds 리그 ID 목록
     * @param type 플레이어 유형
     * @return 플레이어 목록
     */
    List<Player> findAllByLeagueIdInAndType(Collection<Long> leagueIds, PlayerType type);
}
