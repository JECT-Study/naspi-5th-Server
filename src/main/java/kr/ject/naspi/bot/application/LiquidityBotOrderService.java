package kr.ject.naspi.bot.application;

import java.util.List;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.asset.application.OrderableAsset;
import kr.ject.naspi.bot.domain.LiquidityBotOpenOrder;
import kr.ject.naspi.bot.domain.LiquidityBotQuote;
import kr.ject.naspi.bot.domain.LiquidityBotSideAction;
import kr.ject.naspi.bot.domain.LiquidityBotTarget;
import kr.ject.naspi.order.application.LimitOrderService;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.PlaceLimitOrder;
import kr.ject.naspi.order.domain.OrderSide;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 유동성 봇의 종목별 주문 공급 (BOT-03, BOT-04). 보유 자산 범위에서 목표 수량을 정하고 기존 주문과 비교해 유지하거나
 * 취소 후 교체한다. 접수 직전 사용 가능한 자산을 확인해 부족하면 수량을 줄이며 1주도 낼 수 없으면 그 방향만 보류한다.
 *
 * <p>자산 부족을 예외로 처리하지 않고 사전 확인으로 걸러 접수하지 않는다. 접수 중 예외가 나면 바깥 트랜잭션이
 * rollback-only가 되어 같은 회차의 다른 종목·방향까지 롤백되기 때문이다.
 *
 * <p>취소·접수 결과가 불명확한 예외는 잡지 않고 전파한다. 회차 전체가 롤백되어 후속 신규 주문이 제출되지 않고,
 * 다음 폴링이 주문 이력을 다시 읽어 판정부터 다시 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiquidityBotOrderService {

    private final AssetQueryService assetQueryService;
    private final LimitOrderService limitOrderService;

    /**
     * 종목의 매수·매도 기존 주문을 목표와 비교해 유지하거나 교체한다. 리그 락을 잡은 트랜잭션 안에서만 호출한다.
     *
     * <p>순서: 양방향 판정 → 양방향 기존 주문 취소(매수, 매도) → 자산 재조회·목표 재산정 → 신규 제출(매수, 매도).
     * 한쪽의 새 주문을 반대편 기존 주문 취소보다 먼저 제출하지 않는다.
     *
     * @param leagueId 리그 ID
     * @param botPlayerId 봇 플레이어 ID
     * @param stockId 종목 ID
     * @param quote 상·하한가 보정을 마친 호가
     * @param listedStockCount 리그의 상장 종목 수
     * @param openOrders 이 종목의 봇 열린 지정가 주문
     * @return 판정과 목표·취소·접수 수량
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LiquidityBotSupply supply(long leagueId, long botPlayerId, long stockId,
            LiquidityBotQuote quote, int listedStockCount, List<OpenLimitOrder> openOrders) {
        OrderableAsset asset = assetQueryService.getOrderableAsset(leagueId, botPlayerId, stockId);
        LiquidityBotTarget target = LiquidityBotTarget.of(asset.deposit(), asset.quantity(),
                listedStockCount, quote.bidPrice());

        List<LiquidityBotOpenOrder> buyOpen = openOf(openOrders, OrderSide.BUY);
        List<LiquidityBotOpenOrder> sellOpen = openOf(openOrders, OrderSide.SELL);
        LiquidityBotSideAction buy = LiquidityBotSideAction.decide(buyOpen, quote.bidPrice(),
                target.buyQuantity());
        LiquidityBotSideAction sell = LiquidityBotSideAction.decide(sellOpen, quote.askPrice(),
                target.sellQuantity());

        final long buyCanceled = cancel(leagueId, botPlayerId, buy);
        final long sellCanceled = cancel(leagueId, botPlayerId, sell);

        // 취소로 해제된 예약 자산을 반영해 목표를 다시 산정한다.
        LiquidityBotTarget replanned = target;
        if (!buy.cancelOrderIds().isEmpty() || !sell.cancelOrderIds().isEmpty()) {
            OrderableAsset released = assetQueryService.getOrderableAsset(leagueId, botPlayerId,
                    stockId);
            replanned = LiquidityBotTarget.of(released.deposit(), released.quantity(),
                    listedStockCount, quote.bidPrice());
        }

        long buyPlaced = 0;
        if (buy.submits()) {
            OrderableAsset now = assetQueryService.getOrderableAsset(leagueId, botPlayerId,
                    stockId);
            long quantity = LiquidityBotTarget.submittableBuyQuantity(replanned.buyQuantity(),
                    now.orderableDeposit(), quote.bidPrice());
            buyPlaced = place(leagueId, botPlayerId, stockId, OrderSide.BUY, quote.bidPrice(),
                    quantity, replanned.buyQuantity(), now.orderableDeposit());
        }
        long sellPlaced = 0;
        if (sell.submits()) {
            OrderableAsset now = assetQueryService.getOrderableAsset(leagueId, botPlayerId,
                    stockId);
            long quantity = LiquidityBotTarget.submittableSellQuantity(replanned.sellQuantity(),
                    now.orderableQuantity());
            sellPlaced = place(leagueId, botPlayerId, stockId, OrderSide.SELL, quote.askPrice(),
                    quantity, replanned.sellQuantity(), now.orderableQuantity());
        }
        return new LiquidityBotSupply(stockId, replanned.buyQuantity(), replanned.sellQuantity(),
                buy.kind(), sell.kind(), buyCanceled, sellCanceled, buyPlaced, sellPlaced);
    }

    private List<LiquidityBotOpenOrder> openOf(List<OpenLimitOrder> openOrders, OrderSide side) {
        return openOrders.stream()
                .filter(open -> open.side() == side)
                .map(open -> new LiquidityBotOpenOrder(open.orderId(), open.price(),
                        open.remainingQuantity()))
                .toList();
    }

    /** 판정의 기존 주문을 모두 취소하고 취소된 잔량 합계를 돌려준다. 실패하면 예외를 전파한다. */
    private long cancel(long leagueId, long botPlayerId, LiquidityBotSideAction action) {
        long canceled = 0;
        for (long orderId : action.cancelOrderIds()) {
            canceled += limitOrderService.cancelOrder(leagueId, botPlayerId, orderId)
                    .canceledQuantity();
        }
        return canceled;
    }

    private long place(long leagueId, long botPlayerId, long stockId, OrderSide side, long price,
            long quantity, long target, long available) {
        if (quantity < 1) {
            log.debug("유동성 봇 주문 보류: leagueId={}, stockId={}, side={}, target={}, "
                    + "available={}", leagueId, stockId, side, target, available);
            return 0;
        }
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, botPlayerId, stockId,
                side, price, quantity));
        return quantity;
    }
}
