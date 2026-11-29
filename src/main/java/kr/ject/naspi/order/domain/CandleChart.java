package kr.ject.naspi.order.domain;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 체결 기록으로 캔들(시가·고가·저가·종가·거래량)을 집계하는 규칙.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "차트"):
 * <ul>
 *   <li>10분·1시간봉은 KST 시계 기준으로 구분한다 (10분봉 xx:00, xx:10 …, 1시간봉 xx:00). 리그 시작 시각이
 *       봉 경계가 아니면 첫 봉의 시작 시각은 시작 시각이 속한 봉의 경계이고, 리그 시작 이후 체결만 집계한다.
 *       09:00은 10분·1시간의 배수라 거래일 경계를 넘는 봉은 없다.</li>
 *   <li>1일봉 1개는 거래일 1일이다. 1일차는 리그 시작 시각부터 다음 날 오전 9시 전까지다.</li>
 *   <li>리그 시작부터 현재까지의 봉을 오래된 순으로 제공하며 진행 중인 봉을 포함한다.</li>
 *   <li>체결이 없는 봉은 직전 봉 종가(첫 봉은 시초가)로 시·고·저·종가를 채우고 거래량은 0이다.</li>
 * </ul>
 *
 * <p>체결이 있는 봉의 시가는 구간 첫 체결가이며, 고가·저가에 직전 봉 종가를 포함하지 않는다.
 *
 * <p>1일봉 종가는 그 거래일의 확정 종가와 같다. 첫 봉의 기준 가격을 1일차 기준가(시초가)로 주면 다음이 성립한다.
 * <ul>
 *   <li>거래량이 있는 거래일: 확정 종가는 마감 시점 현재가이고, 현재가는 체결로만 바뀌며 마감 후·전환 대기 중에는
 *       체결이 없으므로 그 거래일 마지막 체결가 = 봉 종가다.</li>
 *   <li>거래량이 0인 거래일: 확정 종가는 그 거래일 기준가 = 직전 거래일 확정 종가(1일차는 시초가)이고, 귀납적으로
 *       직전 봉 종가 = 봉 종가다.</li>
 *   <li>아직 마감 전인 거래일 봉의 종가는 지금까지의 마지막 체결가이며, 마감되면 같은 값으로 확정된다.</li>
 * </ul>
 */
public final class CandleChart {

    private static final long MINUTES_PER_HOUR = 60;

    private CandleChart() {
    }

    /**
     * KST 시계 경계로 자른 10분·1시간봉 구간을 만든다.
     *
     * @param size 봉 길이. 1시간을 나누어떨어지게 하는 분 단위 길이 (10분, 1시간)
     * @param leagueStartedAt 리그 시작 일시 (KST)
     * @param now 현재 일시 (KST). 이 시각이 속한 진행 중인 봉까지 만든다
     * @return 오래된 순 봉 구간. 현재가 리그 시작 전이면 빈 목록
     * @throws IllegalArgumentException 봉 길이가 1시간을 나누는 분 단위가 아닌 경우
     */
    public static List<Bucket> clockBuckets(Duration size, LocalDateTime leagueStartedAt,
            LocalDateTime now) {
        long minutes = size.toMinutes();
        if (minutes <= 0 || MINUTES_PER_HOUR % minutes != 0
                || !size.equals(Duration.ofMinutes(minutes))) {
            throw new IllegalArgumentException("1시간을 나누는 분 단위 봉 길이가 아닙니다: " + size);
        }
        List<Bucket> buckets = new ArrayList<>();
        if (now.isBefore(leagueStartedAt)) {
            return buckets;
        }
        LocalDateTime last = floor(now, minutes);
        for (LocalDateTime startedAt = floor(leagueStartedAt, minutes);
                !startedAt.isAfter(last); startedAt = startedAt.plus(size)) {
            LocalDateTime from = startedAt.isBefore(leagueStartedAt) ? leagueStartedAt : startedAt;
            buckets.add(new Bucket(startedAt, from, startedAt.plus(size), null));
        }
        return buckets;
    }

    /**
     * 거래일마다 1개인 1일봉 구간을 만든다. 시작 일시가 현재 이하인 거래일까지 만든다.
     *
     * @param days 일차 순서의 거래일 구간
     * @param now 현재 일시 (KST)
     * @return 오래된 순 봉 구간. 봉 시작 시각은 거래일 시작 일시(1일차는 리그 시작 일시)다
     */
    public static List<Bucket> dayBuckets(List<DayRange> days, LocalDateTime now) {
        return days.stream()
                .filter(day -> !day.startsAt().isAfter(now))
                .map(day -> new Bucket(day.startsAt(), day.startsAt(), day.endsAt(),
                        day.dayNumber()))
                .toList();
    }

    /**
     * 봉 구간마다 체결을 집계한다.
     *
     * @param buckets 오래된 순 봉 구간
     * @param trades 체결 일시·ID 오름차순 체결
     * @param initialPrice 첫 봉에 체결이 없을 때 쓰는 가격 (시초가, 원)
     * @return 봉 구간 순서의 캔들
     */
    public static List<Candle> aggregate(List<Bucket> buckets, List<TradePoint> trades,
            long initialPrice) {
        List<Candle> candles = new ArrayList<>(buckets.size());
        long previousClose = initialPrice;
        int index = 0;
        for (Bucket bucket : buckets) {
            while (index < trades.size() && bucket.precedes(trades.get(index))) {
                index++;
            }
            Candle candle = null;
            while (index < trades.size() && bucket.contains(trades.get(index))) {
                TradePoint trade = trades.get(index);
                candle = candle == null
                        ? new Candle(bucket.startedAt(), trade.price(), trade.price(),
                                trade.price(), trade.price(), trade.quantity())
                        : candle.add(trade);
                index++;
            }
            if (candle == null) {
                candle = new Candle(bucket.startedAt(), previousClose, previousClose,
                        previousClose, previousClose, 0);
            }
            candles.add(candle);
            previousClose = candle.closePrice();
        }
        return candles;
    }

    /** 봉 길이(분) 단위로 내린 KST 시계 경계. 초·나노초는 버린다. */
    private static LocalDateTime floor(LocalDateTime at, long minutes) {
        return at.truncatedTo(ChronoUnit.HOURS).plusMinutes(at.getMinute() / minutes * minutes);
    }

    /**
     * 1일봉을 만들 거래일 구간.
     *
     * @param dayNumber 거래일 번호
     * @param startsAt 시작 일시 (KST, 포함)
     * @param endsAt 종료 일시 (KST, 미포함)
     */
    public record DayRange(int dayNumber, LocalDateTime startsAt, LocalDateTime endsAt) {
    }

    /**
     * 봉 하나의 표시 시작 시각과 집계 구간.
     *
     * @param startedAt 봉 시작 시각 (KST, 표시용)
     * @param from 집계 구간 시작 (KST, 포함)
     * @param until 집계 구간 끝 (KST, 미포함)
     * @param tradingDay 1일봉의 거래일 번호. 1일봉은 체결 일시 대신 체결의 거래일 번호로 집계한다
     *     (거래일 거래량과 같은 기준). 10분·1시간봉은 {@code null}
     */
    public record Bucket(LocalDateTime startedAt, LocalDateTime from, LocalDateTime until,
            Integer tradingDay) {

        /**
         * 봉 구간을 만든다.
         *
         * @param startedAt 봉 시작 시각
         * @param from 집계 구간 시작
         * @param until 집계 구간 끝
         * @param tradingDay 1일봉의 거래일 번호. 그 외 {@code null}
         */
        public Bucket {
            Objects.requireNonNull(startedAt, "startedAt");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(until, "until");
        }

        /** 체결이 이 봉에 속하는지 판단한다. */
        boolean contains(TradePoint trade) {
            if (tradingDay != null) {
                return trade.tradingDay() == tradingDay;
            }
            return !trade.executedAt().isBefore(from) && trade.executedAt().isBefore(until);
        }

        /** 체결이 이 봉보다 앞선 구간에 속하는지 판단한다. */
        boolean precedes(TradePoint trade) {
            if (tradingDay != null) {
                return trade.tradingDay() < tradingDay;
            }
            return trade.executedAt().isBefore(from);
        }
    }

    /**
     * 봉 하나.
     *
     * @param startedAt 봉 시작 시각 (KST)
     * @param openPrice 시가 (원). 구간 첫 체결가, 체결이 없으면 직전 봉 종가
     * @param highPrice 고가 (원)
     * @param lowPrice 저가 (원)
     * @param closePrice 종가 (원). 구간 마지막 체결가, 체결이 없으면 직전 봉 종가
     * @param volume 거래량 (주). 체결 수량 합
     */
    public record Candle(LocalDateTime startedAt, long openPrice, long highPrice, long lowPrice,
            long closePrice, long volume) {

        private Candle add(TradePoint trade) {
            return new Candle(startedAt, openPrice, Math.max(highPrice, trade.price()),
                    Math.min(lowPrice, trade.price()), trade.price(), volume + trade.quantity());
        }
    }
}
