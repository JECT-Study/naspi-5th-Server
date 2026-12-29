package kr.ject.naspi.websocket.application.topic.chart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.ject.naspi.global.exception.ErrorCode;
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
import kr.ject.naspi.websocket.application.TopicMessagePublisher;
import kr.ject.naspi.websocket.application.TopicPublishExecutor;
import kr.ject.naspi.websocket.domain.TopicMessage;
import kr.ject.naspi.websocket.infra.TopicSubscriptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.EventListener;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

class CandleChartTopicTest {

    private static final String CANDLES = "/topic/leagues/1/stocks/3/candles";
    private static final LocalDateTime T1420 = LocalDateTime.of(2026, 11, 9, 14, 20);
    private static final LocalDateTime T1430 = LocalDateTime.of(2026, 11, 9, 14, 30);
    private static final kr.ject.naspi.trade.application.CandleInterval TRADE_MINUTE_10 =
            kr.ject.naspi.trade.application.CandleInterval.MINUTE_10;
    private static final kr.ject.naspi.trade.application.CandleInterval TRADE_HOUR_1 =
            kr.ject.naspi.trade.application.CandleInterval.HOUR_1;
    private static final kr.ject.naspi.trade.application.CandleInterval TRADE_DAY_1 =
            kr.ject.naspi.trade.application.CandleInterval.DAY_1;

    private final TopicSubscriptions subscriptions = mock(TopicSubscriptions.class);
    private final CandleQueryService candleQueryService = mock(CandleQueryService.class);
    private final StockQueryService stockQueryService = mock(StockQueryService.class);
    private final TopicMessagePublisher publisher = mock(TopicMessagePublisher.class);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 9, 14, 32);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final Clock clock = Clock.fixed(NOW.atZone(KST).toInstant(), KST);
    private final CandleChartTopic topic = new CandleChartTopic(subscriptions, candleQueryService,
            stockQueryService, publisher, clock);

    @BeforeEach
    void setUp() {
        given(stockQueryService.findAllByLeagueId(1L)).willReturn(List.of(
                new LeagueStock(3L, "진영전자", "소개", null, 30L, 10_000L),
                new LeagueStock(4L, "민영식품", "소개", null, 31L, 10_000L)));
        given(stockQueryService.findAllByLeagueId(2L)).willReturn(List.of(
                new LeagueStock(5L, "다른리그", "소개", null, 40L, 10_000L)));
    }

    @Test
    @DisplayName("토픽 캔들 항목의 필드 이름·타입은 과거 캔들 조회 REST 응답 항목과 같다")
    void candleSameStructureAsRest() throws ClassNotFoundException {
        Class<?> rest = Class.forName("kr.ject.naspi.trade.api.candle.CandleResponse");

        assertThat(types(Candle.class)).isEqualTo(types(rest));
    }

    @Test
    @DisplayName("토픽 봉 단위 값은 과거 캔들 조회 REST의 interval 값과 같다")
    void intervalsSameAsRest() {
        assertThat(Arrays.stream(CandleInterval.values()).map(Enum::name))
                .containsExactlyElementsOf(Arrays.stream(
                        kr.ject.naspi.trade.application.CandleInterval.values())
                        .map(Enum::name).toList());
    }

    @Test
    @DisplayName("체결되면 해당 종목 구독자에게 봉 단위별 전체 캔들의 마지막 2개와 종목명, 계산 시각을 발행한다")
    void publishRecentCandlesOnTradeCompleted() {
        subscribe(1L, CANDLES);
        givenCandles(1L, 3L);

        topic.onTradeCompleted(trade(1L, 3L));

        verify(publisher).publish(new TopicMessage(CANDLES, CandleChartResponse.TYPE,
                new CandleChartResponse("진영전자", List.of(
                        new Series(CandleInterval.MINUTE_10, List.of(
                                new Candle(T1420, 10_000, 10_200, 9_900, 10_100, 7),
                                new Candle(T1430, 10_100, 10_300, 10_100, 10_300, 2))),
                        new Series(CandleInterval.HOUR_1, List.of(
                                new Candle(LocalDateTime.of(2026, 11, 9, 14, 0), 10_000, 10_300,
                                        9_900, 10_300, 9))),
                        new Series(CandleInterval.DAY_1, List.of())), NOW)));
    }

    @Test
    @DisplayName("체결된 종목을 구독하지 않았으면 캔들을 조회하지도 발행하지도 않는다")
    void noSubscriberNoQuery() {
        subscribe(1L, "/topic/leagues/1/stocks/4/candles", "/topic/leagues/1/stocks/3/orderbook");

        topic.onTradeCompleted(trade(1L, 3L));

        verifyNoInteractions(candleQueryService, publisher);
    }

    @Test
    @DisplayName("현재가가 바뀌면 그 리그에서 구독 중인 종목마다 캔들을 발행하고, 바뀌지 않은 리그는 조회하지 않는다")
    void publishOnCurrentPricesChanged() {
        subscribe(1L, CANDLES, "/topic/leagues/1/stocks/3/orderbook");
        subscribe(2L, "/topic/leagues/2/stocks/5/candles");
        givenCandles(1L, 3L);

        topic.onCurrentPricesChanged(new CurrentPricesChanged(Set.of(1L)));

        verify(publisher).publish(argThat(message -> message.destination().equals(CANDLES)));
        verifyNoMoreInteractions(publisher);
        verify(candleQueryService, never()).getCandles(eq(2L), anyLong(), any());
    }

    @Test
    @DisplayName("현재가 변경은 트랜잭션 밖에서 발행되므로 일반 리스너로 받고, 웹소켓 발행 스레드 풀에서 비동기로 발행한다")
    void priceListenerRunsOnTopicPool() throws NoSuchMethodException {
        var method = CandleChartTopic.class.getMethod("onCurrentPricesChanged",
                CurrentPricesChanged.class);

        assertThat(method.getAnnotation(Async.class).value())
                .isEqualTo(TopicPublishExecutor.BEAN_NAME);
        assertThat(method.isAnnotationPresent(EventListener.class)).isTrue();
        assertThat(method.isAnnotationPresent(TransactionalEventListener.class)).isFalse();
    }

    @Test
    @DisplayName("주기 발행은 구독 중인 캔들 차트 경로마다 그 종목의 캔들을 만든다")
    void produceForEverySubscribedStock() {
        given(subscriptions.subscribedDestinations("/topic/leagues/")).willReturn(Set.of(
                CANDLES, "/topic/leagues/2/stocks/5/candles",
                "/topic/leagues/1/stocks/3/orderbook", "/topic/leagues/1/stocks"));
        givenCandles(1L, 3L);
        givenCandles(2L, 5L);

        List<TopicMessage> messages = topic.produce();

        assertThat(messages).extracting(TopicMessage::destination)
                .containsExactly(CANDLES, "/topic/leagues/2/stocks/5/candles");
        assertThat(messages).extracting(m -> ((CandleChartResponse) m.payload()).stockName())
                .containsExactly("진영전자", "다른리그");
        verify(candleQueryService, never()).getCandles(anyLong(), eq(4L), any());
    }

    @Test
    @DisplayName("구독자가 없으면 주기 발행 메시지를 만들지 않는다")
    void produceNothingWithoutSubscribers() {
        given(subscriptions.subscribedDestinations("/topic/leagues/")).willReturn(Set.of());

        assertThat(topic.produce()).isEmpty();
        verifyNoInteractions(candleQueryService);
    }

    @Test
    @DisplayName("시작 전 리그처럼 봉이 하나도 없으면 발행하지 않는다")
    void noCandlesNoMessage() {
        subscribe(1L, CANDLES);
        given(candleQueryService.getCandles(eq(1L), eq(3L), any())).willReturn(List.of());

        topic.onTradeCompleted(trade(1L, 3L));

        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("한 종목의 캔들 조회가 실패해도(DB 오류·데이터 불일치) 다른 종목 발행은 계속된다")
    void failureIsolatedPerStock() {
        given(subscriptions.subscribedDestinations("/topic/leagues/")).willReturn(Set.of(
                CANDLES, "/topic/leagues/1/stocks/4/candles",
                "/topic/leagues/2/stocks/5/candles"));
        given(candleQueryService.getCandles(1L, 3L, TRADE_MINUTE_10))
                .willThrow(new QueryTimeoutException("timeout"));
        given(candleQueryService.getCandles(1L, 4L, TRADE_MINUTE_10))
                .willThrow(new NaspiBizException(ErrorCode.STOCK_NOT_FOUND));
        givenCandles(2L, 5L);

        assertThat(topic.produce()).extracting(TopicMessage::destination)
                .containsExactly("/topic/leagues/2/stocks/5/candles");
    }

    @Test
    @DisplayName("체결 발행은 커밋 이후 웹소켓 발행 스레드 풀에서 비동기로 한다")
    void tradeListenerRunsAfterCommitOnTopicPool() throws NoSuchMethodException {
        var method = CandleChartTopic.class.getMethod("onTradeCompleted", TradeCompleted.class);

        assertThat(method.getAnnotation(Async.class).value())
                .isEqualTo(TopicPublishExecutor.BEAN_NAME);
        assertThat(method.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
    }

    private void subscribe(long leagueId, String... destinations) {
        given(subscriptions.subscribedDestinations("/topic/leagues/" + leagueId + "/stocks/"))
                .willReturn(Set.of(destinations));
    }

    /**
     * 종목의 전체 캔들 조회 결과. 10분봉 3개(마지막 2개만 발행), 1시간봉 1개(리그 첫 시간), 1일봉 없음
     * (봉 단위별 변환만 확인하는 값).
     */
    private void givenCandles(long leagueId, long stockId) {
        given(candleQueryService.getCandles(leagueId, stockId, TRADE_MINUTE_10))
                .willReturn(List.of(
                        new CandleView(T1420.minusMinutes(10), 10_000, 10_000, 10_000, 10_000, 0),
                        new CandleView(T1420, 10_000, 10_200, 9_900, 10_100, 7),
                        new CandleView(T1430, 10_100, 10_300, 10_100, 10_300, 2)));
        given(candleQueryService.getCandles(leagueId, stockId, TRADE_HOUR_1))
                .willReturn(List.of(new CandleView(LocalDateTime.of(2026, 11, 9, 14, 0), 10_000,
                        10_300, 9_900, 10_300, 9)));
        given(candleQueryService.getCandles(leagueId, stockId, TRADE_DAY_1))
                .willReturn(List.of());
    }

    private static TradeCompleted trade(long leagueId, long stockId) {
        return new TradeCompleted(leagueId, stockId, 7L);
    }

    private static Set<String> types(Class<?> recordClass) {
        return Arrays.stream(recordClass.getRecordComponents())
                .map(component -> component.getName() + ":" + component.getType().getSimpleName())
                .collect(Collectors.toSet());
    }
}
