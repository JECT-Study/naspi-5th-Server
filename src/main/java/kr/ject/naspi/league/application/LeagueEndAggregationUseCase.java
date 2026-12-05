package kr.ject.naspi.league.application;

import java.time.LocalDateTime;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueResultRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import kr.ject.naspi.league.domain.TradingDayRepository;
import kr.ject.naspi.league.domain.TradingSchedule;
import kr.ject.naspi.market.application.StockTradingDayService;
import kr.ject.naspi.order.application.OpenOrderClosingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 종료 후 집계 (LEA-12, LEA-13). {@link LeagueEndUseCase}가 종료 상태로 전환해 커밋한 리그의 결과를 집계한다.
 * 결과 스냅샷({@code league_result})이 저장되면 집계가 끝난 것이다.
 *
 * <p>리그 행을 잠근 채 한 리그의 집계를 한 트랜잭션으로 처리한다. 종료 상태에서는 주문 접수·체결·거래일 전환이
 * 막혀 있고, 회원 탈퇴 주문 취소 같은 일괄 취소는 같은 락으로 직렬화된다. 처리 순서는 다음과 같다 (README
 * "리그 종료").
 * <ol>
 *   <li>밀린 거래일 전환 보정: 1~6일차 중 마감하지 않은 거래일을 일차 순으로 마감한다
 *       ({@link TradingDayChangeUseCase#catchUpAfterEnd}).</li>
 *   <li>7일차 마감: market 7일차 종가 확정(MKT-06) 후 거래일 마감을 기록한다.</li>
 *   <li>order 미체결 지정가 주문 전체 취소·예약 해제(ORD-10). 취소 시각은 리그 종료 시각이다.</li>
 *   <li>market 종료 평가 가격(MKT-07)으로 asset 총자산 집계(AST-08) 후 순위·결과 스냅샷 저장(LEA-13,
 *       {@link LeagueResultUseCase}). 취소가 끝나 예약 자산이 0인 상태에서 산정해야 하므로 미체결 취소 뒤에
 *       호출한다. 결과 산정이 같은 집계로 7일차 거래일별 자산 집계(LEA-18)도 저장한다.</li>
 * </ol>
 *
 * <p>처리 중 오류가 나면 그 리그의 집계 전체가 롤백되어 결과가 없는 종료 상태로 남고, {@link LeagueEndScheduler}가
 * 다음 실행에서 다시 처리한다. 그동안 결과 조회는 집계 중(215)으로 응답한다. 집계는 알림을 보내지 않는다.
 */
@Service
@RequiredArgsConstructor
public class LeagueEndAggregationUseCase {

    private final LeagueRepository leagueRepository;
    private final LeagueResultRepository leagueResultRepository;
    private final TradingDayRepository tradingDayRepository;
    private final TradingDayChangeUseCase tradingDayChangeUseCase;
    private final StockTradingDayService stockTradingDayService;
    private final OpenOrderClosingService openOrderClosingService;
    private final LeagueResultUseCase leagueResultUseCase;

    /**
     * 종료 상태이고 결과가 아직 없는 리그를 집계한다.
     *
     * @param leagueId 리그 ID
     * @param now 실행 시각
     * @return 집계했으면 true. 리그가 없거나, 종료 상태가 아니거나, 이미 결과가 있으면 false
     */
    @Transactional
    public boolean aggregate(long leagueId, LocalDateTime now) {
        // 주문 취소·거래일 전환과 같은 리그 락. 동시에 실행돼도 한쪽이 끝난 뒤 결과 유무로 건너뛴다.
        League league = leagueRepository.findWithLockById(leagueId).orElse(null);
        if (league == null || league.getStatus() != LeagueStatus.ENDED
                || leagueResultRepository.existsByLeagueId(leagueId)) {
            return false;
        }
        // 1~6일차 중 놓친 거래일 전환을 먼저 끝내 7일차 시세 행까지 만든다
        tradingDayChangeUseCase.catchUpAfterEnd(leagueId, now);
        // 7일차 종가 확정과 마감 기록
        stockTradingDayService.closeLastTradingDay(leagueId, TradingSchedule.TRADING_DAYS);
        tradingDayRepository.findByLeagueIdAndDayNumber(leagueId, TradingSchedule.TRADING_DAYS)
                .orElseThrow(() -> new IllegalStateException(
                        "마지막 거래일이 없습니다. leagueId=" + leagueId))
                .closeLast(now);
        // 남은 지정가 미체결 주문은 거래일 구분 없이 리그 종료 사유로 취소한다
        openOrderClosingService.cancelAllOfLeague(leagueId, now);
        // 종료 평가 가격으로 최종 총자산·순위를 산정해 결과 스냅샷을 저장한다
        leagueResultUseCase.calculate(leagueId, league.getEndsAt(), now);
        return true;
    }
}
