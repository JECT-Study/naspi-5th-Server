package kr.ject.naspi.trade.application;

import java.time.LocalDateTime;
import java.util.Optional;
import kr.ject.naspi.asset.application.AssetTradeService;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.market.application.StockExecutionService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.trade.domain.Trade;
import kr.ject.naspi.trade.domain.TradeOrder;
import kr.ject.naspi.trade.domain.TradeRepository;
import kr.ject.naspi.trade.domain.TradeSide;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 현재가 즉시 체결 (ORD-02, ORD-03, ORD-06).
 *
 * <p>정책 (docs/policies/v1/domain/order.md "체결"): 상대 주문과 관계없이 전량 즉시 체결하고, 체결가는 서버가 주문을
 * 처리하는 시점의 현재가다. 화면에 보이던 가격과 달라도 거절하지 않는다. 체결은 현재가를 바꾸지 않는다.
 *
 * <p>한 트랜잭션에서 리그 락 → 현재가 확인 → 자산 정산 → 체결 기록 → 거래량 순으로 처리한다. 뉴스의 주가 반영,
 * 거래일 전환, 리그 종료도 같은 락을 쓰므로 체결가는 변경 전이나 후의 확정된 가격 하나다.
 */
@Service
@RequiredArgsConstructor
class TradeExecutionService {

    private final LeagueTradingService leagueTradingService;
    private final StockQueryService stockQueryService;
    private final AssetTradeService assetTradeService;
    private final StockExecutionService stockExecutionService;
    private final TradeRepository tradeRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 주문을 현재가로 전량 체결한다. 같은 요청 ID로 이미 체결했으면 새로 체결하지 않고 처음 결과를 돌려준다.
     *
     * @param order 주문
     * @return 체결 결과
     * @throws NaspiBizException 수량이 1주 미만이거나, 거래할 수 없는 리그이거나, 리그에 없는 종목이거나, 현금·보유
     *     수량이 부족하거나, 거래일 전환 처리 전인 경우 ({@link ErrorCode#TRADING_DAY_CHANGE_PENDING})
     */
    @Transactional
    public TradeResult execute(TradeOrder order) {
        // 처음 요청이 체결된 뒤 리그가 종료됐어도 재시도에는 처음 결과를 준다
        Optional<TradeResult> previous = findPrevious(order);
        if (previous.isPresent()) {
            return previous.get();
        }
        Trade.validateQuantity(order.quantity());

        // 체결 일시는 락을 잡은 뒤에 정한다. 기다린 시간만큼 오래된 시각이면 거래일이 어긋날 수 있다
        LocalDateTime now = leagueTradingService.lockForTrading(order.leagueId());
        // 락을 기다리는 동안 같은 요청이 먼저 체결됐을 수 있다
        previous = findPrevious(order);
        if (previous.isPresent()) {
            return previous.get();
        }
        int tradingDay = leagueTradingService.requireTradingDayOpened(order.leagueId(), now);
        long price = stockQueryService.getTradingPrice(order.leagueId(), order.stockId());
        settle(order, price);
        Trade trade = tradeRepository.save(Trade.execute(order, tradingDay, price, now));
        stockExecutionService.applyExecution(order.leagueId(), order.stockId(), tradingDay,
                order.quantity());
        eventPublisher.publishEvent(
                new TradeCompleted(order.leagueId(), order.stockId(), order.playerId()));
        return TradeResult.from(trade);
    }

    private Optional<TradeResult> findPrevious(TradeOrder order) {
        return tradeRepository.findByPlayerIdAndRequestId(order.playerId(), order.requestId())
                .map(TradeResult::from);
    }

    private void settle(TradeOrder order, long price) {
        if (order.side() == TradeSide.BUY) {
            assetTradeService.buy(order.leagueId(), order.playerId(), order.stockId(), price,
                    order.quantity());
        } else {
            assetTradeService.sell(order.leagueId(), order.playerId(), order.stockId(), price,
                    order.quantity());
        }
    }
}
