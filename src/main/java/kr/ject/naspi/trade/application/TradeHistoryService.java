package kr.ject.naspi.trade.application;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체결 내역 조회 (ORD-13).
 *
 * <p>정책 (docs/policies/v1/domain/order.md "주문 내역 조회"): 진행 중인 리그에서 본인의 체결만 전체 종목 또는 특정 종목
 * 기준으로 조회한다.
 */
@Service
@RequiredArgsConstructor
public class TradeHistoryService {

    private final LeagueQueryService leagueQueryService;
    private final StockQueryService stockQueryService;
    private final TradeRepository tradeRepository;

    /**
     * 로그인 회원 본인의 체결 내역을 최신순으로 조회한다.
     *
     * @param memberId 로그인한 회원 ID
     * @param leagueId 리그 ID
     * @param stockId 종목 ID. {@code null}이면 전체 종목
     * @return 체결 내역. 없으면 빈 목록
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나({@link ErrorCode#FORBIDDEN}), 진행 중인 리그가
     *     아니거나, 리그에 없는 종목인 경우({@link ErrorCode#STOCK_NOT_FOUND})
     */
    @Transactional(readOnly = true)
    public List<TradeHistory> findMine(long memberId, long leagueId, Long stockId) {
        long playerId = leagueQueryService.findPlayerId(memberId, leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.FORBIDDEN));
        leagueQueryService.requireTradable(leagueId);
        Map<Long, LeagueStock> stocks = stockQueryService.findAllByLeagueId(leagueId).stream()
                .collect(Collectors.toMap(LeagueStock::stockId, Function.identity()));
        if (stockId != null && !stocks.containsKey(stockId)) {
            throw new NaspiBizException(ErrorCode.STOCK_NOT_FOUND);
        }
        List<Trade> trades = stockId == null
                ? tradeRepository.findAllByPlayerIdOrderByExecutedAtDescIdDesc(playerId)
                : tradeRepository.findAllByPlayerIdAndStockIdOrderByExecutedAtDescIdDesc(
                        playerId, stockId);
        return trades.stream()
                .map(trade -> TradeHistory.of(trade, stocks.get(trade.getStockId())))
                .toList();
    }
}
