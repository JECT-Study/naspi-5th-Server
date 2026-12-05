package kr.ject.naspi.league.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import kr.ject.naspi.asset.application.InitialAssetAllocationService;
import kr.ject.naspi.asset.application.ListedStock;
import kr.ject.naspi.bot.application.LiquidityBotInitialOrderService;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.PlayerRepository;
import kr.ject.naspi.league.domain.PlayerType;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.league.domain.TradingDayRepository;
import kr.ject.naspi.market.application.StockOpeningService;
import kr.ject.naspi.market.application.StockQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 시작.
 *
 * <p>정책 (docs/policies/v1/domain/league.md "리그 시작 및 운영"): 방장 포함 3명 이상의 참여자가 상장을 마치고
 * 대기자가 없으면 방장이 리그를 시작할 수 있다. 시작 권한은 방장에게만 있고, 시작 이후에는 새로 입장할 수 없다.
 * 모든 참여자의 자산 배분이 끝난 같은 시장 상태에서 거래를 시작한다. 시작 시각으로 종료 시각과 1~7일차 거래일을
 * 확정해 저장한다. 리그별 유동성 봇 플레이어를 1개 만들고 초기 자산 배분에 포함한다.
 *
 * <p>시초가 개시 뒤 유동성 봇이 모든 종목에 초기 매수·매도 주문을 접수·예약하고(하위 모듈 bot), 모든 초기 주문이 접수된
 * 같은 시장 상태에서 거래를 시작한다.
 *
 * <p>초기 자산 배분은 하위 모듈인 asset이, 배분 기준이 되는 상장 종목은 하위 모듈인 market이 관리하므로
 * UseCase로 만들어 두 모듈의 서비스를 직접 호출한다.
 */
@Service
@RequiredArgsConstructor
public class LeagueStartUseCase {

    private final LeagueRepository leagueRepository;
    private final PlayerRepository playerRepository;
    private final TradingDayRepository tradingDayRepository;
    private final StockQueryService stockQueryService;
    private final InitialAssetAllocationService initialAssetAllocationService;
    private final StockOpeningService stockOpeningService;
    private final LiquidityBotInitialOrderService liquidityBotInitialOrderService;
    private final Clock clock;

    /**
     * 방장이 리그를 시작한다.
     *
     * <p>리그 행을 잠그고 처리하므로 시작하는 동안 다른 사용자가 입장하거나 대기실이 만료되지 않는다.
     * 시작 조건을 통과하면 유동성 봇 플레이어를 만든다. 초기 자산 배분을 같은 트랜잭션에서 처리하므로, 배분이 실패하면 리그 시작도 함께 취소되어
     * 자산 배분이 끝나지 않은 리그에서 거래가 열리지 않는다. 봇 초기 주문도 같은
     * 트랜잭션이므로, 접수에 실패하면 리그 시작 전체가 취소된다.
     *
     * @param memberId 시작하는 회원 ID
     * @param leagueId 리그 ID
     * @return 시작한 리그
     * @throws NaspiBizException 리그가 없거나 만료된 대기실인 경우({@code LEAGUE_NOT_FOUND}),
     *         리그에 입장하지 않은 회원인 경우({@code FORBIDDEN}), 이미 시작된 리그인 경우
     *         ({@code LEAGUE_ALREADY_STARTED}), 방장이 아닌 경우({@code LEAGUE_HOST_ONLY}),
     *         시작 조건을 만족하지 않는 경우({@code LEAGUE_NOT_STARTABLE})
     */
    @Transactional
    public StartedLeague start(long memberId, long leagueId) {
        LocalDateTime now = LocalDateTime.now(clock);
        League league = leagueRepository.findWithLockById(leagueId)
                .filter(found -> !found.isUnavailable())
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));

        List<Player> players = playerRepository
                .findAllByLeagueIdAndType(leagueId, PlayerType.NORMAL);
        Player requester = players.stream()
                .filter(player -> Objects.equals(player.getMemberId(), memberId))
                .findFirst()
                .orElseThrow(() -> new NaspiBizException(ErrorCode.FORBIDDEN));

        // 시작 후에는 모두 같은 권한이므로, 방장 확인보다 먼저 이미 시작된 리그인지 알린다.
        if (league.getStatus() != LeagueStatus.WAITING) {
            throw new NaspiBizException(ErrorCode.LEAGUE_ALREADY_STARTED);
        }
        // 방장만 리그를 시작할 수 있다.
        if (!requester.getId().equals(league.getHostPlayerId())) {
            throw new NaspiBizException(ErrorCode.LEAGUE_HOST_ONLY);
        }

        league.start(players, now);
        // 시작 조건 판정(미상장 = 대기자) 뒤에 리그별 유동성 봇을 만든다. 리그 행 락과 WAITING 확인으로 한 번만 생성된다.
        Player bot = playerRepository.save(Player.createBot(leagueId, now));
        tradingDayRepository.saveAll(TradingDay.of(leagueId, league.tradingSchedule()));
        // 모든 참여자가 같은 시장 상태에서 거래를 시작하도록 초기 자산을 배분한다.
        initialAssetAllocationService.allocate(leagueId, listedStocks(leagueId), bot.getId());
        // 모든 종목이 시초가로 거래를 시작한다 (현재가 = 최초 기준가 = 시초가).
        stockOpeningService.open(leagueId);
        // 시초가 개시 뒤, 거래 개시 전에 봇이 모든 종목에 초기 매수·매도 주문을 접수한다 (같은 트랜잭션).
        liquidityBotInitialOrderService.placeInitialOrders(leagueId, bot.getId());
        return new StartedLeague(leagueId, league.getStartedAt(), league.getEndsAt());
    }

    /**
     * 초기 자산 배분 기준이 되는 리그의 상장 종목과 상장자.
     */
    private List<ListedStock> listedStocks(long leagueId) {
        return stockQueryService.findAllByLeagueId(leagueId).stream()
                .map(stock -> new ListedStock(stock.stockId(), stock.listerPlayerId()))
                .toList();
    }
}
