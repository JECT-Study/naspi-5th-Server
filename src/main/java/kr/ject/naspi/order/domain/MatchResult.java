package kr.ject.naspi.order.domain;

import java.util.List;

/**
 * 신규 주문 매칭 결과.
 *
 * @param executions 체결 목록. 체결 순서대로 나열한다
 * @param selfTradePrevented 본인 대기 주문과 체결될 차례가 되어 탐색을 멈췄는지 여부 (지정가·시장가 공통).
 *     잔여 수량의 취소 여부는 주문 상태로 판단한다
 */
public record MatchResult(List<Execution> executions, boolean selfTradePrevented) {

    /**
     * 체결된 수량 합계.
     *
     * @return 체결 수량 합계
     */
    public long executedQuantity() {
        return executions.stream().mapToLong(Execution::quantity).sum();
    }
}
