package kr.ject.naspi.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.order.domain.CandleChart.Bucket;
import kr.ject.naspi.order.domain.CandleChart.Candle;
import kr.ject.naspi.order.domain.CandleChart.DayRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CandleChartTest {

    private static final Duration MINUTE_10 = Duration.ofMinutes(10);
    private static final Duration HOUR_1 = Duration.ofHours(1);
    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 9, 14, 37, 25);

    @Test
    @DisplayName("10분봉·1시간봉은 KST 시계 경계로 자르고, 경계가 아닌 시각에 시작한 리그의 첫 봉 시작 시각은 그 봉의 경계다")
    void clockBuckets_boundaryStart() {
        LocalDateTime now = START.plusMinutes(30);

        List<Bucket> minutes = CandleChart.clockBuckets(MINUTE_10, START, now);
        List<Bucket> hours = CandleChart.clockBuckets(HOUR_1, START, now);
        LocalDateTime onBoundary = LocalDateTime.of(2026, 11, 9, 14, 30);

        assertThat(minutes.getFirst().startedAt()).isEqualTo(LocalDateTime.of(2026, 11, 9, 14, 30));
        assertThat(minutes.getFirst().from()).isEqualTo(START);
        assertThat(minutes).extracting(Bucket::startedAt).containsExactly(
                LocalDateTime.of(2026, 11, 9, 14, 30), LocalDateTime.of(2026, 11, 9, 14, 40),
                LocalDateTime.of(2026, 11, 9, 14, 50), LocalDateTime.of(2026, 11, 9, 15, 0));
        assertThat(hours).extracting(Bucket::startedAt).containsExactly(
                LocalDateTime.of(2026, 11, 9, 14, 0), LocalDateTime.of(2026, 11, 9, 15, 0));
        assertThat(CandleChart.clockBuckets(MINUTE_10, onBoundary, onBoundary))
                .extracting(Bucket::startedAt).containsExactly(onBoundary);
    }

    @Test
    @DisplayName("리그 시작부터 현재 시각이 속한 진행 중인 봉까지 오래된 순으로 제공한다")
    void clockBuckets_includesCurrent() {
        assertThat(CandleChart.clockBuckets(MINUTE_10, START,
                LocalDateTime.of(2026, 11, 9, 15, 9, 59)).getLast().startedAt())
                .isEqualTo(LocalDateTime.of(2026, 11, 9, 15, 0));
        assertThat(CandleChart.clockBuckets(MINUTE_10, START,
                LocalDateTime.of(2026, 11, 9, 15, 10)).getLast().startedAt())
                .isEqualTo(LocalDateTime.of(2026, 11, 9, 15, 10));
        assertThat(CandleChart.clockBuckets(HOUR_1, START,
                LocalDateTime.of(2026, 11, 9, 15, 59, 59)).getLast().startedAt())
                .isEqualTo(LocalDateTime.of(2026, 11, 9, 15, 0));
    }

    @Test
    @DisplayName("09:00은 봉 경계라 거래일을 넘는 10분·1시간봉이 없다")
    void clockBuckets_crossesNine() {
        LocalDateTime nine = LocalDateTime.of(2026, 11, 10, 9, 0);

        List<Bucket> minutes = CandleChart.clockBuckets(MINUTE_10, START, nine.plusMinutes(5));
        List<Bucket> hours = CandleChart.clockBuckets(HOUR_1, START, nine.plusMinutes(5));

        assertThat(minutes).extracting(Bucket::startedAt)
                .contains(nine.minusMinutes(10), nine);
        assertThat(minutes).filteredOn(b -> b.startedAt().equals(nine.minusMinutes(10)))
                .singleElement().extracting(Bucket::until).isEqualTo(nine);
        assertThat(hours).extracting(Bucket::startedAt).contains(nine.minusHours(1), nine);
        assertThat(hours).filteredOn(b -> b.startedAt().equals(nine.minusHours(1)))
                .singleElement().extracting(Bucket::until).isEqualTo(nine);
    }

    @Test
    @DisplayName("봉의 시가는 첫 체결가, 고가·저가는 최고·최저 체결가, 종가는 마지막 체결가, 거래량은 체결 수량 합이다")
    void aggregate_ohlcv() {
        LocalDateTime at = LocalDateTime.of(2026, 11, 9, 14, 40);
        List<Bucket> buckets = CandleChart.clockBuckets(MINUTE_10, START, at.plusMinutes(10));
        List<TradePoint> trades = List.of(
                trade(1, 10_100, 2, START.plusSeconds(10)),
                trade(1, 10_300, 1, at.plusMinutes(1)),
                trade(1, 9_900, 4, at.plusMinutes(5)),
                // 같은 체결 일시면 저장(ID) 순서가 마지막인 체결이 종가다
                trade(1, 10_000, 1, at.plusMinutes(9)),
                trade(1, 10_200, 3, at.plusMinutes(9)),
                // 구간 끝 정각 체결은 다음 봉에 속한다
                trade(1, 10_400, 5, at.plusMinutes(10)));

        List<Candle> candles = CandleChart.aggregate(buckets, trades, 10_000);

        assertThat(candles).containsExactly(
                new Candle(LocalDateTime.of(2026, 11, 9, 14, 30), 10_100, 10_100, 10_100, 10_100,
                        2),
                new Candle(at, 10_300, 10_300, 9_900, 10_200, 9),
                new Candle(at.plusMinutes(10), 10_400, 10_400, 10_400, 10_400, 5));
    }

    @Test
    @DisplayName("체결이 없는 봉은 직전 봉 종가로 시·고·저·종가를 채우고 거래량 0이며, 첫 봉은 시초가 10,000원이다")
    void aggregate_emptyBucket() {
        LocalDateTime at = LocalDateTime.of(2026, 11, 9, 14, 50);
        List<Bucket> buckets = CandleChart.clockBuckets(MINUTE_10, START, at.plusMinutes(10));
        List<TradePoint> trades = List.of(trade(1, 10_500, 3, at.plusMinutes(2)));

        List<Candle> candles = CandleChart.aggregate(buckets, trades, 10_000);

        assertThat(candles).containsExactly(
                new Candle(LocalDateTime.of(2026, 11, 9, 14, 30), 10_000, 10_000, 10_000, 10_000,
                        0),
                new Candle(LocalDateTime.of(2026, 11, 9, 14, 40), 10_000, 10_000, 10_000, 10_000,
                        0),
                new Candle(at, 10_500, 10_500, 10_500, 10_500, 3),
                new Candle(at.plusMinutes(10), 10_500, 10_500, 10_500, 10_500, 0));
    }

    @Test
    @DisplayName("1일봉은 거래일마다 1개이고 시작 시각은 거래일 시작 시각(1일차는 리그 시작 일시)이다")
    void dayBuckets_oneBucketPerTradingDay() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 9, 14, 37);
        List<DayRange> days = List.of(
                new DayRange(1, start, LocalDateTime.of(2026, 11, 10, 9, 0)),
                new DayRange(2, LocalDateTime.of(2026, 11, 10, 9, 0),
                        LocalDateTime.of(2026, 11, 11, 9, 0)),
                new DayRange(3, LocalDateTime.of(2026, 11, 11, 9, 0),
                        LocalDateTime.of(2026, 11, 12, 9, 0)));

        List<Bucket> buckets = CandleChart.dayBuckets(days,
                LocalDateTime.of(2026, 11, 10, 15, 0));
        List<Candle> candles = CandleChart.aggregate(buckets, List.of(
                trade(1, 10_100, 1, start.plusMinutes(1)),
                trade(1, 10_200, 2, LocalDateTime.of(2026, 11, 10, 8, 59)),
                trade(2, 10_400, 3, LocalDateTime.of(2026, 11, 10, 9, 0))), 10_000);

        assertThat(buckets).extracting(Bucket::startedAt)
                .containsExactly(start, LocalDateTime.of(2026, 11, 10, 9, 0));
        assertThat(candles).containsExactly(
                new Candle(start, 10_100, 10_200, 10_100, 10_200, 3),
                new Candle(LocalDateTime.of(2026, 11, 10, 9, 0), 10_400, 10_400, 10_400, 10_400,
                        3));
    }

    @Test
    @DisplayName("00:00~09:00에 시작한 리그의 1일차는 시작 일시부터 다음 날 09:00 전까지 봉 1개다")
    void dayBuckets_earlyMorningStart() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 9, 3, 0);
        List<DayRange> days = List.of(
                new DayRange(1, start, LocalDateTime.of(2026, 11, 10, 9, 0)),
                new DayRange(2, LocalDateTime.of(2026, 11, 10, 9, 0),
                        LocalDateTime.of(2026, 11, 11, 9, 0)));

        List<Bucket> buckets = CandleChart.dayBuckets(days,
                LocalDateTime.of(2026, 11, 9, 11, 0));
        List<Candle> candles = CandleChart.aggregate(buckets, List.of(
                trade(1, 10_100, 1, LocalDateTime.of(2026, 11, 9, 8, 0)),
                trade(1, 9_800, 2, LocalDateTime.of(2026, 11, 9, 10, 0))), 10_000);

        assertThat(candles).containsExactly(new Candle(start, 10_100, 10_100, 9_800, 9_800, 3));
    }

    private static TradePoint trade(int tradingDay, long price, long quantity,
            LocalDateTime executedAt) {
        return new TradePoint(tradingDay, price, quantity, executedAt);
    }
}
