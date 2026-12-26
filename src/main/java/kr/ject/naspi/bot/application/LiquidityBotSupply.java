package kr.ject.naspi.bot.application;

import kr.ject.naspi.bot.domain.LiquidityBotSideAction;

/**
 * 한 종목의 유동성 공급 결과. 유지·보류한 방향은 접수 수량이 0이고, 취소하지 않은 방향은 취소 수량이 0이다.
 *
 * @param stockId 종목 ID
 * @param buyTarget 매수 목표 수량
 * @param sellTarget 매도 목표 수량
 * @param buyAction 매수 방향 판정
 * @param sellAction 매도 방향 판정
 * @param buyCanceled 취소한 매수 잔량
 * @param sellCanceled 취소한 매도 잔량
 * @param buyPlaced 접수한 매수 수량
 * @param sellPlaced 접수한 매도 수량
 */
record LiquidityBotSupply(long stockId, long buyTarget, long sellTarget,
        LiquidityBotSideAction.Kind buyAction, LiquidityBotSideAction.Kind sellAction,
        long buyCanceled, long sellCanceled, long buyPlaced, long sellPlaced) {
}
