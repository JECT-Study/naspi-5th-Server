package kr.ject.naspi.order.application;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.TradingDayPeriod;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.order.domain.CandleChart;
import kr.ject.naspi.order.domain.CandleChart.Bucket;
import kr.ject.naspi.order.domain.CandleChart.DayRange;
import kr.ject.naspi.order.domain.TradeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 과거 캔들 조회 (WS-06).
 *
 * <p>정책 (docs/policies/v1/domain/market.md "차트"): 실제 체결 데이터로 종목별 캔들과 거래량을 제공한다. 리그
 * 시작부터 현재까지(종료된 리그는 종료 시각까지)의 봉을 오래된 순으로 제공하며 진행 중인 봉을 포함한다. 봉 경계와
 * 체결이 없는 봉의 규칙은 {@link CandleChart}에 있다.
 *
 * <p>첫 봉의 기준 가격은 1일차 기준가(시초가 10,000원)다. 그래서 1일봉 종가는 같은 거래일의 확정 종가와 같다
 * ({@link CandleChart} 참고).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CandleQueryService {

    private static final int FIRST_TRADING_DAY = 1;

    private final LeagueQueryService leagueQueryService;
    private final StockQueryService stockQueryService;
    private final TradeRepository tradeRepository;
    private final Clock clock;

    /**
     * 로그인 회원이 리그 종목의 캔들을 조회한다.
     *
     * @param memberId 로그인한 회원 ID
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param interval 봉 단위
     * @return 오래된 순 캔들. 시작 전 리그(대기실)면 빈 목록
     * @throws NaspiBizException 리그에 입장하지 않은 회원이거나({@link ErrorCode#FORBIDDEN}), 리그가 없거나
     *     ({@link ErrorCode#LEAGUE_NOT_FOUND}), 종료 시각이 지난 리그이거나
     *     ({@link ErrorCode#LEAGUE_ALREADY_ENDED}), 리그에 없는 종목인 경우
     *     ({@link ErrorCode#STOCK_NOT_FOUND})
     */
    public List<CandleView> getCandles(long memberId, long leagueId, long stockId,
            CandleInterval interval) {
        leagueQueryService.requireAccessiblePlayer(memberId, leagueId);
        return getCandles(leagueId, stockId, interval);
    }

    /**
     * 접근 확인 없이 리그 종목의 캔들을 조회한다. 구독 권한을 따로 확인하는 호출자(WebSocket)용이다. 종료 시각
     * 이후에 호출해도 종료 시각까지의 봉만 만든다.
     *
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param interval 봉 단위
     * @return 오래된 순 캔들. 시작 전 리그(대기실)면 빈 목록
     * @throws NaspiBizException 리그가 없거나({@link ErrorCode#LEAGUE_NOT_FOUND}), 리그에 없는 종목인 경우
     *     ({@link ErrorCode#STOCK_NOT_FOUND})
     */
    public List<CandleView> getCandles(long leagueId, long stockId, CandleInterval interval) {
        // 리그가 없으면 종목 확인보다 먼저 LEAGUE_NOT_FOUND로 거절한다.
        List<TradingDayPeriod> periods = leagueQueryService.findTradingDayPeriods(leagueId);
        boolean listed = stockQueryService.findAllByLeagueId(leagueId).stream()
                .anyMatch(stock -> stock.stockId() == stockId);
        if (!listed) {
            throw new NaspiBizException(ErrorCode.STOCK_NOT_FOUND);
        }
        if (periods.isEmpty()) {
            return List.of();
        }
        LocalDateTime startedAt = periods.getFirst().startsAt();
        // 종료 시각 정각에는 마지막 봉이 끝났으므로 종료 시각 직전까지만 봉을 만든다.
        LocalDateTime lastMoment = periods.getLast().endsAt().minusNanos(1);
        LocalDateTime now = LocalDateTime.now(clock);
        if (now.isAfter(lastMoment)) {
            now = lastMoment;
        }
        List<Bucket> buckets = switch (interval) {
            case MINUTE_10 -> CandleChart.clockBuckets(Duration.ofMinutes(10), startedAt, now);
            case HOUR_1 -> CandleChart.clockBuckets(Duration.ofHours(1), startedAt, now);
            case DAY_1 -> CandleChart.dayBuckets(periods.stream()
                    .map(period -> new DayRange(period.dayNumber(), period.startsAt(),
                            period.endsAt()))
                    .toList(), now);
        };
        long initialPrice = stockQueryService
                .getDailyPriceLimit(leagueId, stockId, FIRST_TRADING_DAY).basePrice();
        return CandleChart.aggregate(buckets, tradeRepository.findPointsByStockId(stockId),
                        initialPrice).stream()
                .map(candle -> new CandleView(candle.startedAt(), candle.openPrice(),
                        candle.highPrice(), candle.lowPrice(), candle.closePrice(),
                        candle.volume()))
                .toList();
    }
}
