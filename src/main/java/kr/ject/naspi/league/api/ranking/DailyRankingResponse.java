package kr.ject.naspi.league.api.ranking;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import kr.ject.naspi.league.application.DailyRankingView;

/**
 * 진행 중인 리그의 일일 랭킹.
 *
 * @param leagueId 리그 ID
 * @param published 순위 공개 여부. 첫 순위 공개 전(대기실, 1일차)이면 {@code false}
 * @param tradingDay 기준 거래일 번호 (직전 거래일). 공개 전이면 {@code null}
 * @param tradingDate 기준 거래일자 (KST). 공개 전이면 {@code null}
 * @param players 순위 순 참여자. 공개 전이면 빈 목록
 */
public record DailyRankingResponse(long leagueId, boolean published, Integer tradingDay,
        LocalDate tradingDate, List<PlayerResponse> players) {

    static DailyRankingResponse from(DailyRankingView view) {
        return new DailyRankingResponse(view.leagueId(), view.published(), view.tradingDay(),
                view.tradingDate(), view.players().stream().map(PlayerResponse::from).toList());
    }

    /**
     * 참여자 한 명의 일일 순위.
     *
     * @param rank 순위 (1부터, 공동 순위면 같은 값)
     * @param playerId 플레이어 ID
     * @param name 표시 이름
     * @param stockName 참여자가 상장한 종목 이름
     * @param totalAsset 기준 거래일 종료 시점 총자산 (원)
     * @param returnRate 총자산 수익률 (%, 소수 첫째 자리)
     * @param me 조회한 회원 본인 여부
     */
    public record PlayerResponse(int rank, long playerId, String name, String stockName,
            long totalAsset, BigDecimal returnRate, boolean me) {

        static PlayerResponse from(DailyRankingView.RankedPlayer player) {
            return new PlayerResponse(player.rank(), player.playerId(), player.name(),
                    player.stockName(), player.totalAsset(), player.returnRate(), player.me());
        }
    }
}
