package kr.ject.naspi.league.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 진행 중인 리그의 일일 랭킹 (LEA-19). 직전 거래일 종료 시점의 총자산 기준 순위다.
 *
 * @param leagueId 리그 ID
 * @param published 순위 공개 여부. 첫 순위 공개 전(대기실, 1일차)이면 {@code false}
 * @param tradingDay 기준 거래일 번호 (직전 거래일, 1~6). 공개 전이면 {@code null}
 * @param tradingDate 기준 거래일자 (직전 거래일이 시작한 KST 날짜). 공개 전이면 {@code null}
 * @param players 순위 순 참여자. 공동 순위는 상장 일시가 이른 참여자가 먼저다. 공개 전이면 빈 목록
 */
public record DailyRankingView(long leagueId, boolean published, Integer tradingDay,
        LocalDate tradingDate, List<RankedPlayer> players) {

    /**
     * 목록을 복사해 변경할 수 없게 만든다.
     */
    public DailyRankingView {
        players = List.copyOf(players);
    }

    /**
     * 첫 순위 공개 전의 일일 랭킹.
     *
     * @param leagueId 리그 ID
     * @return 공개되지 않은 빈 랭킹
     */
    static DailyRankingView notPublished(long leagueId) {
        return new DailyRankingView(leagueId, false, null, null, List.of());
    }

    /**
     * 참여자 한 명의 일일 순위.
     *
     * @param playerId 플레이어 ID
     * @param rank 순위 (1부터, 공동 순위면 같은 값)
     * @param name 표시 이름
     * @param stockName 참여자가 상장한 종목 이름
     * @param totalAsset 기준 거래일 종료 시점 총자산 (원)
     * @param returnRate 총자산 수익률 (%, 소수 첫째 자리)
     * @param me 조회한 회원 본인 여부
     */
    public record RankedPlayer(long playerId, int rank, String name, String stockName,
            long totalAsset, BigDecimal returnRate, boolean me) {
    }
}
