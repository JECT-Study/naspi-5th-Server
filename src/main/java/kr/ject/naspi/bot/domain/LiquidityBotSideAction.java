package kr.ject.naspi.bot.domain;

import java.util.List;

/**
 * 한 종목의 한 방향(매수 또는 매도)에 대한 유지·교체 판정 결과 (정책 6.7).
 *
 * <p>종목별 매수·매도 대기 주문은 각각 최대 1건만 관리한다. 2건 이상 열려 있으면 모두 취소하고 1건으로 교체한다.
 *
 * @param kind 판정 종류
 * @param cancelOrderIds 취소할 기존 주문 ID (오름차순 입력 순서)
 */
public record LiquidityBotSideAction(Kind kind, List<Long> cancelOrderIds) {

    /** 판정 종류. */
    public enum Kind {
        /** 가격·잔량이 새 목표와 같아 기존 주문을 유지한다. */
        KEEP,
        /** 기존 잔량을 취소하고 새 목표로 제출한다. */
        REPLACE,
        /** 기존 주문 없이 새로 제출한다. */
        PLACE,
        /** 기존 잔량을 취소하고 제출을 보류한다. */
        CANCEL_AND_HOLD,
        /** 취소할 것도 낼 것도 없다. */
        NONE
    }

    public LiquidityBotSideAction {
        cancelOrderIds = List.copyOf(cancelOrderIds);
    }

    /**
     * 기존 주문과 새 가격·목표 수량을 비교해 판정한다.
     *
     * @param open 그 방향의 열린 봇 주문
     * @param price 새 주문 가격 (1 이상)
     * @param target 새 목표 수량 (0 이상)
     * @return 판정 결과
     * @throws IllegalArgumentException 가격이 1 미만이거나 목표 수량이 음수인 경우
     */
    public static LiquidityBotSideAction decide(List<LiquidityBotOpenOrder> open, long price,
            long target) {
        if (price < 1) {
            throw new IllegalArgumentException("가격은 1원 이상이어야 합니다: " + price);
        }
        if (target < 0) {
            throw new IllegalArgumentException("목표 수량은 0 이상이어야 합니다: " + target);
        }
        if (open.isEmpty()) {
            return new LiquidityBotSideAction(target >= 1 ? Kind.PLACE : Kind.NONE, List.of());
        }
        List<Long> ids = open.stream().map(LiquidityBotOpenOrder::orderId).toList();
        if (target == 0) {
            return new LiquidityBotSideAction(Kind.CANCEL_AND_HOLD, ids);
        }
        if (open.size() == 1 && open.getFirst().price() == price
                && open.getFirst().remainingQuantity() == target) {
            return new LiquidityBotSideAction(Kind.KEEP, List.of());
        }
        return new LiquidityBotSideAction(Kind.REPLACE, ids);
    }

    /** 새 주문을 제출하는 판정인지 여부. */
    public boolean submits() {
        return kind == Kind.REPLACE || kind == Kind.PLACE;
    }
}
