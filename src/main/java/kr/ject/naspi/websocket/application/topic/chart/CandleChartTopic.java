package kr.ject.naspi.websocket.application.topic.chart;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.market.application.CurrentPricesChanged;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.trade.application.CandleQueryService;
import kr.ject.naspi.trade.application.CandleView;
import kr.ject.naspi.trade.application.TradeCompleted;
import kr.ject.naspi.websocket.api.response.chart.CandleChartResponse;
import kr.ject.naspi.websocket.api.response.chart.CandleChartResponse.Candle;
import kr.ject.naspi.websocket.api.response.chart.CandleChartResponse.Series;
import kr.ject.naspi.websocket.api.response.chart.CandleInterval;
import kr.ject.naspi.websocket.application.PeriodicTopic;
import kr.ject.naspi.websocket.application.TopicMessagePublisher;
import kr.ject.naspi.websocket.application.TopicPublishExecutor;
import kr.ject.naspi.websocket.domain.TopicMessage;
import kr.ject.naspi.websocket.infra.TopicSubscriptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 캔들 차트 토픽: {@code /topic/leagues/{leagueId}/stocks/{stockId}/candles}.
 *
 * <p>과거 캔들은 최초 접속 시 REST로 받고, 이 토픽은 봉 단위별 최근 2개 캔들(이전 봉, 현재 봉)만
 * 보낸다. 캔들은 과거 캔들 조회({@link CandleQueryService})를 봉 단위마다 호출해 그 마지막 2개를 쓴다.
 * <ul>
 *   <li>현재가 변경({@link CurrentPricesChanged}): 그 리그에서 구독 중인 종목. 현재 봉의 종가·고가·저가가
 *       바뀐다.</li>
 *   <li>체결({@link TradeCompleted}) 커밋 후: 그 종목. 현재 봉의 거래량이 바뀐다.</li>
 *   <li>주기 발행({@link PeriodicTopic}): 구독 중인 모든 종목. 변동이 없어도 봉 구간이 넘어가면 직전 종가로
 *       열린 새 봉을 보낸다.</li>
 * </ul>
 * 구독자가 없으면 조회하지 않는다. 종목 단위로 예외를 원인별로 잡아 기록만 하므로 한 종목의 실패가 다른 종목
 * 발행이나 체결 트랜잭션에 영향을 주지 않는다.
 *
 * <p>이벤트 발행은 웹소켓 발행 스레드 풀에서 비동기로 한다. 이벤트를 낸 스레드를 막지 않고, 커밋 직후 원래
 * 트랜잭션의 DB 커넥션을 쥔 채 조회용 커넥션을 하나 더 잡지 않기 위해서다. 같은 종목이 짧은 간격으로 여러 번
 * 발행될 수 있고 메시지 순서가 바뀔 수 있다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CandleChartTopic implements PeriodicTopic {

    /** 구독 경로. 리그 입장자만 구독. */
    static final Pattern DESTINATION =
            Pattern.compile("^/topic/leagues/(\\d+)/stocks/(\\d+)/candles$");

    /** 봉 단위마다 보내는 최근 캔들 수 (이전 봉, 현재 봉). */
    static final int RECENT_COUNT = 2;

    private static final String PREFIX = "/topic/leagues/";

    private final TopicSubscriptions subscriptions;
    private final CandleQueryService candleQueryService;
    private final StockQueryService stockQueryService;
    private final TopicMessagePublisher publisher;
    private final Clock clock;

    @Override
    public String name() {
        return "candles";
    }

    @Override
    public String destinationPrefix() {
        return PREFIX;
    }

    /**
     * 구독 중인 모든 종목의 최근 캔들을 만든다. 조회에 실패한 종목은 건너뛴다.
     *
     * @return 구독 중인 종목별 메시지
     */
    @Override
    public List<TopicMessage> produce() {
        return messages("주기", PREFIX).toList();
    }

    /**
     * 현재가가 바뀐 리그에서 구독 중인 종목마다 최근 캔들을 발행한다.
     *
     * @param event 현재가 변경 이벤트
     */
    @Async(TopicPublishExecutor.BEAN_NAME)
    @EventListener
    public void onCurrentPricesChanged(CurrentPricesChanged event) {
        event.leagueIds().stream()
                .sorted()
                .flatMap(leagueId -> messages("현재가 변경", leaguePrefix(leagueId)))
                .forEach(publisher::publish);
    }

    /**
     * 체결 커밋 후 해당 종목 구독자에게 최근 캔들을 발행한다.
     *
     * @param event 체결 이벤트
     */
    @Async(TopicPublishExecutor.BEAN_NAME)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTradeCompleted(TradeCompleted event) {
        String destination = destination(event.leagueId(), event.stockId());
        if (!subscriptions.subscribedDestinations(leaguePrefix(event.leagueId()))
                .contains(destination)) {
            return;
        }
        message("체결", event.leagueId(), event.stockId()).ifPresent(publisher::publish);
    }

    /** 경로 접두어 아래에서 구독 중인 종목마다 메시지를 만든다. 조회에 실패한 종목은 건너뛴다. */
    private Stream<TopicMessage> messages(String trigger, String prefix) {
        return subscriptions.subscribedDestinations(prefix).stream()
                .map(DESTINATION::matcher)
                .filter(Matcher::matches)
                .map(matcher -> new StockKey(Long.parseLong(matcher.group(1)),
                        Long.parseLong(matcher.group(2))))
                .distinct()
                .sorted()
                .map(key -> message(trigger, key.leagueId(), key.stockId()))
                .flatMap(Optional::stream);
    }

    /**
     * 종목 하나의 최근 캔들 메시지를 만든다. 실패는 원인별로 기록만 하고 빈 값을 돌려준다.
     *
     * <p>메시지 변환·브로커 전달 실패는 {@link TopicMessagePublisher}가 처리한다.
     */
    private Optional<TopicMessage> message(String trigger, long leagueId, long stockId) {
        try {
            LocalDateTime asOf = LocalDateTime.now(clock);
            List<Series> series = Arrays.stream(CandleInterval.values())
                    .map(interval -> new Series(interval, recentCandles(leagueId, stockId,
                            interval)))
                    .toList();
            if (series.stream().allMatch(s -> s.candles().isEmpty())) {
                // 시작 전 리그(대기실)는 봉이 없다
                return Optional.empty();
            }
            return Optional.of(new TopicMessage(destination(leagueId, stockId),
                    CandleChartResponse.TYPE,
                    new CandleChartResponse(stockName(leagueId, stockId), series, asOf)));
        } catch (NaspiBizException e) {
            // 리그·종목이 없어진 경우 등 데이터 불일치
            log.warn("캔들 발행 실패 (캔들 계산 불가): trigger={}, leagueId={}, stockId={}, code={}",
                    trigger, leagueId, stockId, e.getErrorCode());
        } catch (DataAccessException | TransactionException e) {
            // 일시적인 DB 오류. 다음 변동이나 주기 발행 때 최신 상태가 다시 발행된다
            log.warn("캔들 발행 실패 (DB 조회 실패): trigger={}, leagueId={}, stockId={}",
                    trigger, leagueId, stockId, e);
        } catch (RuntimeException e) {
            log.error("캔들 발행 실패 (예상하지 못한 오류): trigger={}, leagueId={}, stockId={}",
                    trigger, leagueId, stockId, e);
        }
        return Optional.empty();
    }

    private String stockName(long leagueId, long stockId) {
        return stockQueryService.findAllByLeagueId(leagueId).stream()
                .filter(stock -> stock.stockId() == stockId)
                .map(LeagueStock::name)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("리그에 종목이 없습니다. leagueId="
                        + leagueId + ", stockId=" + stockId));
    }

    /** 봉 단위 하나의 전체 캔들에서 마지막 {@link #RECENT_COUNT}개. 봉이 그보다 적으면 있는 만큼. */
    private List<Candle> recentCandles(long leagueId, long stockId, CandleInterval interval) {
        List<CandleView> candles = candleQueryService.getCandles(leagueId, stockId,
                kr.ject.naspi.trade.application.CandleInterval.valueOf(interval.name()));
        return candles.subList(Math.max(0, candles.size() - RECENT_COUNT), candles.size())
                .stream()
                .map(CandleChartTopic::toCandle)
                .toList();
    }

    private static Candle toCandle(CandleView view) {
        return new Candle(view.startedAt(), view.openPrice(), view.highPrice(), view.lowPrice(),
                view.closePrice(), view.volume());
    }

    private static String leaguePrefix(long leagueId) {
        return PREFIX + leagueId + "/stocks/";
    }

    static String destination(long leagueId, long stockId) {
        return leaguePrefix(leagueId) + stockId + "/candles";
    }

    /** 구독 중인 종목. 리그·종목 ID 순으로 발행한다. */
    private record StockKey(long leagueId, long stockId) implements Comparable<StockKey> {

        @Override
        public int compareTo(StockKey other) {
            int byLeague = Long.compare(leagueId, other.leagueId);
            return byLeague != 0 ? byLeague : Long.compare(stockId, other.stockId);
        }
    }
}
