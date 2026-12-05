package kr.ject.naspi.league.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import kr.ject.naspi.league.application.LeagueResultView.DailyAsset;
import kr.ject.naspi.league.application.LeagueResultView.ListedStock;
import kr.ject.naspi.league.application.LeagueResultView.ResultHolding;
import kr.ject.naspi.league.application.LeagueResultView.ResultPlayer;
import kr.ject.naspi.league.application.LeagueResultView.ResultStock;
import kr.ject.naspi.league.domain.DailyAssetSnapshotRepository;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueResult;
import kr.ject.naspi.league.domain.LeagueResultHolding;
import kr.ject.naspi.league.domain.LeagueResultHoldingRepository;
import kr.ject.naspi.league.domain.LeagueResultPlayer;
import kr.ject.naspi.league.domain.LeagueResultPlayerRepository;
import kr.ject.naspi.league.domain.LeagueResultRepository;
import kr.ject.naspi.league.domain.LeagueResultStockRepository;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.PlayerRepository;
import kr.ject.naspi.league.domain.PlayerType;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 종료된 리그의 최종 결과 조회 (LEA-14). 리그 종료 때 확정한 결과 스냅샷(league_result 등)을 읽고, 종목 이름은
 * 하위 모듈인 market의 종목 조회 서비스로 붙인다. 그래서 Service가 아니라 UseCase다.
 *
 * <p>정책 (docs/policies/v1/domain/league.md "리그 결과", "리그 시작 및 운영"): 최종 순위와 참여자별 현금,
 * 주식 종목별 보유 수량 및 평가액, 총자산을 공개하고, 본인의 거래일별 현금·보유 주식 평가금액·총자산 추이를
 * 공개한다. 총자산이 같으면 공동 순위로 표시하고 상장 일시가 이른 참여자를 먼저 표시한다. 최종 결과 페이지는
 * 영구 보관한다.
 *
 * <p>정책 (docs/policies/v1/domain/member.md "회원 탈퇴"): 종료 후 탈퇴한 참여자는 확정된 결과를 유지하고 표시
 * 이름만 '탈퇴한 사용자'로 바꾼다. 저장된 표시 이름 행은 고치지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeagueResultQueryUseCase {

    private final LeagueRepository leagueRepository;
    private final PlayerRepository playerRepository;
    private final LeagueResultRepository leagueResultRepository;
    private final LeagueResultPlayerRepository leagueResultPlayerRepository;
    private final LeagueResultHoldingRepository leagueResultHoldingRepository;
    private final LeagueResultStockRepository leagueResultStockRepository;
    private final DailyAssetSnapshotRepository dailyAssetSnapshotRepository;
    private final StockQueryService stockQueryService;
    private final Clock clock;

    /**
     * 종료된 리그의 최종 결과를 조회한다. 리그에 입장한 회원(참여자)만 조회할 수 있다.
     *
     * <p>입장 여부를 먼저 확인해 입장하지 않은 회원에게는 리그 상태를 알리지 않는다 (없는 리그도
     * {@code FORBIDDEN}).
     *
     * <p>본인 거래일별 자산 추이는 조회자 본인 행만 읽는다. 조회자는 로그인한 회원이고 탈퇴한 회원은 삭제되어
     * 로그인할 수 없으므로, 탈퇴자 행은 섞이지 않는다. 그래서 탈퇴자 행을 따로 거르지 않는다.
     *
     * @param memberId 조회하는 회원 ID
     * @param leagueId 리그 ID
     * @return 리그 최종 결과
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나({@code FORBIDDEN}), 리그가 없거나 만료·삭제된
     *         대기실이거나({@code LEAGUE_NOT_FOUND}), 종료 시각이 지났지만 종료 처리 전이거나
     *         ({@code LEAGUE_RESULT_CALCULATING}), 종료 시각 전인 경우({@code LEAGUE_NOT_ENDED})
     * @throws NaspiRuntimeException 종료된 리그인데 결과가 없는 경우 (데이터 오류)
     */
    public LeagueResultView getResult(long memberId, long leagueId) {
        Player viewer = playerRepository.findByLeagueIdAndMemberId(leagueId, memberId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.FORBIDDEN));
        League league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        league.requireResultReady(LocalDateTime.now(clock));

        LeagueResult result = leagueResultRepository.findByLeagueId(leagueId)
                .orElseThrow(() -> new NaspiRuntimeException(
                        "종료된 리그에 결과가 없습니다. leagueId=" + leagueId));
        List<LeagueResultPlayer> rows =
                leagueResultPlayerRepository.findAllByLeagueResultId(result.getId());
        Map<Long, List<LeagueResultHolding>> holdingsByRow = leagueResultHoldingRepository
                .findAllByLeagueResultPlayerIdIn(rows.stream().map(LeagueResultPlayer::getId)
                        .toList())
                .stream()
                .collect(Collectors.groupingBy(LeagueResultHolding::getLeagueResultPlayerId));
        Map<Long, Player> players = playerRepository
                .findAllByLeagueIdAndType(leagueId, PlayerType.NORMAL).stream()
                .collect(Collectors.toMap(Player::getId, Function.identity()));
        List<LeagueStock> leagueStocks = stockQueryService.findAllByLeagueId(leagueId);
        Map<Long, LeagueStock> stocksById = leagueStocks.stream()
                .collect(Collectors.toMap(LeagueStock::stockId, Function.identity()));
        Map<Long, LeagueStock> stocksByLister = leagueStocks.stream()
                .collect(Collectors.toMap(LeagueStock::listerPlayerId, Function.identity()));

        List<ResultStock> stocks = leagueResultStockRepository
                .findAllByLeagueResultId(result.getId()).stream()
                .map(stock -> new ResultStock(stock.getStockId(),
                        nameOf(stocksById.get(stock.getStockId())),
                        stock.getFinalEvaluationPrice()))
                .sorted(Comparator.comparingLong(ResultStock::stockId))
                .toList();

        // 저장 순서(id)에 기대지 않고 순위, 상장 일시, 플레이어 ID 순으로 정렬한다.
        List<ResultPlayer> resultPlayers = rows.stream()
                .sorted(Comparator.comparingInt(LeagueResultPlayer::getFinalRank)
                        .thenComparing(row -> playerOf(players, row).getListedAt(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(LeagueResultPlayer::getPlayerId))
                .map(row -> toResultPlayer(row, playerOf(players, row), viewer,
                        stocksByLister.get(row.getPlayerId()),
                        holdingsByRow.getOrDefault(row.getId(), List.of()), stocksById))
                .toList();

        List<DailyAsset> myDailyAssets = dailyAssetSnapshotRepository
                .findAllByLeagueIdAndPlayerIdOrderByTradingDay(leagueId, viewer.getId()).stream()
                .map(snapshot -> new DailyAsset(snapshot.getTradingDay(), snapshot.getCash(),
                        snapshot.getStockValuation(), snapshot.getTotalAsset()))
                .toList();

        return new LeagueResultView(league.getId(), league.getName().getValue(),
                league.getStartedAt(), league.getEndsAt(), stocks, resultPlayers, myDailyAssets);
    }

    private static ResultPlayer toResultPlayer(LeagueResultPlayer row, Player player,
            Player viewer, LeagueStock listedStock, List<LeagueResultHolding> holdings,
            Map<Long, LeagueStock> stocksById) {
        List<ResultHolding> resultHoldings = holdings.stream()
                .sorted(Comparator.comparing(LeagueResultHolding::getStockId))
                .map(holding -> {
                    LeagueStock stock = stocksById.get(holding.getStockId());
                    return new ResultHolding(holding.getStockId(), nameOf(stock),
                            stock == null ? null : stock.color(), holding.getQuantity(),
                            holding.getValuation());
                })
                .toList();
        return new ResultPlayer(row.getPlayerId(), row.getFinalRank(),
                displayNameOf(row, player), row.getPlayerId().equals(viewer.getId()),
                row.getFinalTotalAsset(), row.getFinalCash(), row.getFinalProfit(),
                row.getFinalReturnRate(),
                listedStock == null ? null
                        : new ListedStock(listedStock.stockId(), listedStock.name()),
                resultHoldings);
    }

    /**
     * 결과에 보여줄 표시 이름. 종료 후 탈퇴한 참여자는 '탈퇴한 사용자'다. 종료 전 탈퇴자는 결과 행이 없으므로
     * 여기서 탈퇴로 판정되는 참여자는 종료 시각 이후 탈퇴자뿐이다.
     */
    private static String displayNameOf(LeagueResultPlayer row, Player player) {
        return player.isWithdrawn() ? Player.WITHDRAWN_DISPLAY_NAME : row.getDisplayName();
    }

    private static Player playerOf(Map<Long, Player> players, LeagueResultPlayer row) {
        Player player = players.get(row.getPlayerId());
        if (player == null) {
            throw new NaspiRuntimeException("결과 참여자의 플레이어가 없습니다. playerId="
                    + row.getPlayerId());
        }
        return player;
    }

    private static String nameOf(LeagueStock stock) {
        return stock == null ? null : stock.name();
    }
}
