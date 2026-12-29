package kr.ject.naspi.league.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import kr.ject.naspi.league.application.DailyRankingView.RankedPlayer;
import kr.ject.naspi.league.domain.DailyAssetSnapshot;
import kr.ject.naspi.league.domain.DailyAssetSnapshotRepository;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.PlayerRepository;
import kr.ject.naspi.league.domain.PlayerType;
import kr.ject.naspi.league.domain.Ranked;
import kr.ject.naspi.league.domain.Ranking;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.league.domain.TradingDayRepository;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 진행 중인 리그의 일일 랭킹 조회 (LEA-19). 거래일별 자산 집계(LEA-18)로 직전 거래일 순위를 조회할 때 계산하고
 * 저장하지 않는다. 종목 이름은 하위 모듈 market에서, 수익률은 하위 모듈 asset에서 받으므로 Service가 아니라
 * UseCase다.
 *
 * <p>정책 (docs/policies/v1/domain/league.md "일일 랭킹"):
 * <ul>
 *   <li>거래일별 자산 집계로 직전 거래일 종료 시점의 총자산이 높은 순서로 순위를 산정한다. 총자산이 같으면
 *       공동 순위이고, 다음 순위는 해당 순위에 동점자 수를 더해 산정하며, 상장 일시가 이른 참여자를 먼저
 *       표시한다.</li>
 *   <li>수익률은 거래일 종료 시점 총자산에 자산 조회의 총자산 수익률 기준을 적용한다.</li>
 *   <li>순위 산정 전에 탈퇴한 참여자는 산정에서 제외한다. 산정 뒤에 탈퇴하면 다음 갱신까지 순위를 유지하고 표시
 *       이름만 '탈퇴한 사용자'로 바꾼다.</li>
 *   <li>첫 거래일 종료 후 다음 거래일 09:00 KST에 첫 순위를 공개하고, 매 거래일 09:00 KST에 직전 거래일 집계로
 *       갱신한다. 대기실과 첫 거래일에는 공개하지 않는다.</li>
 *   <li>오전 9시 이후 새 집계가 끝나기 전까지는 이전 순위를 유지하고, 집계가 끝나면 갱신한다.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DailyRankingQueryUseCase {

    private final LeagueRepository leagueRepository;
    private final PlayerRepository playerRepository;
    private final TradingDayRepository tradingDayRepository;
    private final DailyAssetSnapshotRepository dailyAssetSnapshotRepository;
    private final LeagueQueryService leagueQueryService;
    private final StockQueryService stockQueryService;
    private final AssetQueryService assetQueryService;
    private final Clock clock;

    /**
     * 진행 중인 리그의 일일 랭킹을 조회한다. 리그에 입장한 회원만 조회할 수 있다.
     *
     * <p>기준 거래일은 현재 거래일의 직전 거래일부터 1일차까지 거슬러 올라가며 처음 만나는 마감된 거래일이다.
     * 09:00 이후 새 집계(마감)가 끝나기 전에는 이전 순위를 유지하고, 밀린 전환이 여러 날이어도 마감된 최신
     * 거래일을 보여 준다. 마감된 거래일이 없으면 공개하지 않는다. 7일차에는 6일차 집계까지 보여 주고, 종료
     * 시각부터는 접근할 수 없다 (최종 순위는 리그 결과가 담당). 거래일의 마감과 집계 저장은 거래일 전환
     * 트랜잭션에서 함께 커밋되므로, 마감된 거래일에 집계가 없으면 데이터 오류다.
     *
     * @param memberId 조회하는 회원 ID
     * @param leagueId 리그 ID
     * @return 일일 랭킹. 대기실·1일차이거나 마감된 거래일이 없으면 공개되지 않은 빈 랭킹
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나({@code FORBIDDEN}), 리그가 없거나 만료·삭제된
     *         대기실이거나({@code LEAGUE_NOT_FOUND}), 종료된 리그인 경우({@code LEAGUE_ALREADY_ENDED})
     * @throws NaspiRuntimeException 마감된 기준 거래일에 집계가 없거나, 집계 대상의 플레이어가 없는 경우 (데이터 오류)
     */
    public DailyRankingView getDailyRanking(long memberId, long leagueId) {
        final long viewerId = leagueQueryService.requireAccessiblePlayer(memberId, leagueId);
        League league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        if (league.getStatus() != LeagueStatus.STARTED) {
            return DailyRankingView.notPublished(leagueId);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int previousDay = league.tradingSchedule().dayNumberAt(now) - 1;
        // 다음 산정 결과(마감·집계)가 나오기 전까지 이전 결과를 유지한다.
        Optional<TradingDay> latestClosed = tradingDayRepository
                .findAllByLeagueIdOrderByDayNumber(leagueId).stream()
                .filter(day -> day.getDayNumber() <= previousDay && day.isClosed())
                .max(Comparator.comparingInt(TradingDay::getDayNumber));
        if (latestClosed.isEmpty()) {
            return DailyRankingView.notPublished(leagueId);
        }
        TradingDay tradingDay = latestClosed.get();
        final int rankingDay = tradingDay.getDayNumber();

        List<DailyAssetSnapshot> snapshots =
                dailyAssetSnapshotRepository.findAllByLeagueIdAndTradingDay(leagueId, rankingDay);
        if (snapshots.isEmpty()) {
            throw new NaspiRuntimeException("마감된 거래일의 자산 집계가 없습니다. leagueId="
                    + leagueId + ", tradingDay=" + rankingDay);
        }
        Map<Long, Player> players = playerRepository
                .findAllByLeagueIdAndType(leagueId, PlayerType.NORMAL).stream()
                .collect(Collectors.toMap(Player::getId, Function.identity()));
        List<DailyAssetSnapshot> targets = snapshots.stream()
                .filter(snapshot -> !withdrawnBeforeRanking(playerOf(players, snapshot), snapshot,
                        tradingDay))
                .toList();

        Comparator<DailyAssetSnapshot> tieOrder = Comparator
                .comparing((DailyAssetSnapshot snapshot) -> playerOf(players, snapshot)
                        .getListedAt(), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(DailyAssetSnapshot::getPlayerId);
        List<Ranked<DailyAssetSnapshot>> ranked =
                Ranking.rank(targets, DailyAssetSnapshot::getTotalAsset, tieOrder);

        Map<Long, String> names = leagueQueryService.getPlayerNames(leagueId,
                targets.stream().map(DailyAssetSnapshot::getPlayerId).toList());
        Map<Long, String> stockNames = stockQueryService.findAllByLeagueId(leagueId).stream()
                .collect(Collectors.toMap(LeagueStock::listerPlayerId, LeagueStock::name));

        List<RankedPlayer> rankedPlayers = ranked.stream()
                .map(entry -> {
                    DailyAssetSnapshot snapshot = entry.entry();
                    long playerId = snapshot.getPlayerId();
                    return new RankedPlayer(playerId, entry.rank(), names.get(playerId),
                            stockNames.get(playerId), snapshot.getTotalAsset(),
                            assetQueryService.totalReturnRateOf(snapshot.getTotalAsset()),
                            playerId == viewerId);
                })
                .toList();
        return new DailyRankingView(leagueId, true, rankingDay,
                tradingDay.getStartsAt().toLocalDate(), rankedPlayers);
    }

    /**
     * 순위 산정 전에 탈퇴했는지 확인한다. 거래일 종료 뒤라도 집계 전에 탈퇴했으면 자산이 이미 소멸돼 총자산이 0원으로
     * 집계된다. 탈퇴하지 않은 참여자의 총자산은 0원이 될 수 없다.
     */
    private static boolean withdrawnBeforeRanking(Player player, DailyAssetSnapshot snapshot,
            TradingDay tradingDay) {
        return player.isWithdrawnBefore(tradingDay.getEndsAt())
                || player.isWithdrawn() && snapshot.getTotalAsset() == 0;
    }

    private static Player playerOf(Map<Long, Player> players, DailyAssetSnapshot snapshot) {
        Player player = players.get(snapshot.getPlayerId());
        if (player == null) {
            throw new NaspiRuntimeException("자산 집계의 플레이어가 없습니다. playerId="
                    + snapshot.getPlayerId());
        }
        return player;
    }
}
