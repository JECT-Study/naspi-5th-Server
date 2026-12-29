package kr.ject.naspi.league.application;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 종료된 리그의 최종 결과 (LEA-14). 리그 종료 때 확정한 결과 스냅샷을 그대로 담는다.
 *
 * @param leagueId 리그 ID
 * @param name 리그 이름
 * @param startedAt 리그 시작 일시 (KST)
 * @param endsAt 리그 종료 일시 (KST)
 * @param stocks 리그 종목별 종료 평가 가격. 종목 ID 순
 * @param players 최종 순위 순 참여자 결과. 공동 순위는 상장 일시가 이른 참여자가 먼저다
 * @param myDailyAssets 조회한 참여자 본인의 거래일별 자산 추이. 거래일 오름차순
 */
public record LeagueResultView(long leagueId, String name, LocalDateTime startedAt,
        LocalDateTime endsAt, List<ResultStock> stocks, List<ResultPlayer> players,
        List<DailyAsset> myDailyAssets) {

    /**
     * 리그 종목과 종료 평가 가격.
     *
     * @param stockId 종목 ID
     * @param name 종목 이름
     * @param finalEvaluationPrice 종료 평가 가격 (1주당 원, 종료 시점의 현재가)
     */
    public record ResultStock(long stockId, String name, long finalEvaluationPrice) {
    }

    /**
     * 참여자 최종 결과.
     *
     * @param playerId 플레이어 ID
     * @param rank 최종 순위 (1부터, 공동 순위면 같은 값)
     * @param name 표시 이름. 종료 후 탈퇴한 참여자면 '탈퇴한 사용자'
     * @param me 조회한 회원 본인 여부
     * @param totalAsset 최종 총자산 (원)
     * @param cash 최종 현금 (원)
     * @param profit 최종 손익 (원, {@code 최종 총자산 − 1억 원})
     * @param returnRate 최종 수익률 (%, 소수 첫째 자리)
     * @param stock 참여자가 상장한 종목. 종목 정보가 없으면 {@code null}
     * @param holdings 종목별 보유. 종목 ID 순
     */
    public record ResultPlayer(long playerId, int rank, String name, boolean me, long totalAsset,
            long cash, long profit, BigDecimal returnRate, ListedStock stock,
            List<ResultHolding> holdings) {
    }

    /**
     * 참여자가 상장한 종목.
     *
     * @param stockId 종목 ID
     * @param name 종목 이름
     */
    public record ListedStock(long stockId, String name) {
    }

    /**
     * 종목별 보유 수량과 평가액.
     *
     * @param stockId 종목 ID
     * @param stockName 종목 이름
     * @param stockColor 종목 프로필 색 번호 (1~10). 색 배정 전에 상장된 기존 종목이면 {@code null}
     * @param quantity 보유 수량 (주)
     * @param valuation 평가액 (원, {@code 보유 수량 × 종료 평가 가격})
     */
    public record ResultHolding(long stockId, String stockName, Integer stockColor,
            long quantity, long valuation) {
    }

    /**
     * 거래일 자산.
     *
     * @param tradingDay 거래일 번호 (1~7)
     * @param cash 현금 (원)
     * @param stockValuation 보유 주식 평가금액 (원). 마지막 거래일은 종료 평가 가격으로 평가한다
     * @param totalAsset 총자산 (원)
     */
    public record DailyAsset(int tradingDay, long cash, long stockValuation, long totalAsset) {
    }
}
