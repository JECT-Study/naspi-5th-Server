package kr.ject.naspi.trade.domain;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 현재가 변동 이력과 체결 수량으로 캔들(시가·고가·저가·종가·거래량)을 집계하는 규칙.
 *
 * <p>정책 (docs/policies/v1/domain/market.md "차트"):
 * <ul>
 *   <li>10분·1시간봉은 KST 시계 기준으로 구분한다 (10분봉 xx:00, xx:10 …, 1시간봉 xx:00). 리그 시작 시각이
 *       봉 경계가 아니면 첫 봉의 시작 시각은 시작 시각이 속한 봉의 경계이고, 리그 시작 이후만 집계한다.
 *       09:00은 10분·1시간의 배수라 거래일 경계를 넘는 봉은 없다.</li>
 *   <li>1일봉 1개는 거래일 1일이다. 1일차는 리그 시작 시각부터 다음 날 오전 9시 전까지다.</li>
 *   <li>리그 시작부터 현재까지의 봉을 오래된 순으로 제공하며 진행 중인 봉을 포함한다.</li>
 *   <li>시가는 봉 시작 시점의 현재가, 즉 직전 봉 종가(첫 봉은 시초가)다. 고가·저가는 시가를 포함한다.</li>
 *   <li>현재가 변동이 없는 봉은 시·고·저·종가가 모두 직전 봉 종가다.</li>
 *   <li>거래량은 체결 수량 합이고, 체결이 없으면 0이다.</li>
 * </ul>
 *
 * <p>1일봉은 변동·체결에 기록된 거래일 번호로 집계하므로 종가가 그 거래일의 확정 종가와 같다.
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
            buckets.add(new Bucket(startedAt, startedAt.plus(size), null));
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
                .map(day -> new Bucket(day.startsAt(), day.endsAt(), day.dayNumber()))
                .toList();
    }

    /**
     * 봉 구간마다 현재가 변동과 체결 수량을 집계한다.
     *
     * @param buckets 오래된 순 봉 구간
     * @param prices 반영 순서의 현재가 변동
     * @param volumes 체결 순서의 체결 수량
     * @param openingPrice 첫 봉의 시가 (시초가, 원)
     * @return 봉 구간 순서의 캔들
     */
    public static List<Candle> aggregate(List<Bucket> buckets, List<PricePoint> prices,
            List<VolumePoint> volumes, long openingPrice) {
        List<Candle> candles = new ArrayList<>(buckets.size());
        long current = openingPrice;
        int priceIndex = 0;
        int volumeIndex = 0;
        for (Bucket bucket : buckets) {
            final long open = current;
            long high = current;
            long low = current;
            for (; priceIndex < prices.size(); priceIndex++) {
                PricePoint point = prices.get(priceIndex);
                if (bucket.endsBefore(point.tradingDay(), point.at())) {
                    break;
                }
                current = point.price();
                high = Math.max(high, current);
                low = Math.min(low, current);
            }
            long volume = 0;
            for (; volumeIndex < volumes.size(); volumeIndex++) {
                VolumePoint point = volumes.get(volumeIndex);
                if (bucket.endsBefore(point.tradingDay(), point.at())) {
                    break;
                }
                volume += point.quantity();
            }
            candles.add(new Candle(bucket.startedAt(), open, high, low, current, volume));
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
     * 봉 하나의 표시 시작 시각과 집계 구간의 끝. 앞 봉이 끝난 뒤부터 이 봉이 끝나기 전까지를 집계한다.
     *
     * @param startedAt 봉 시작 시각 (KST, 표시용)
     * @param until 집계 구간 끝 (KST, 미포함)
     * @param tradingDay 1일봉의 거래일 번호. 1일봉은 일시 대신 변동·체결에 기록된 거래일 번호로 집계한다
     *     (확정 종가, 거래일 거래량과 같은 기준). 10분·1시간봉은 {@code null}
     */
    public record Bucket(LocalDateTime startedAt, LocalDateTime until, Integer tradingDay) {

        /**
         * 봉 구간을 만든다.
         *
         * @param startedAt 봉 시작 시각
         * @param until 집계 구간 끝
         * @param tradingDay 1일봉의 거래일 번호. 그 외 {@code null}
         */
        public Bucket {
            Objects.requireNonNull(startedAt, "startedAt");
            Objects.requireNonNull(until, "until");
        }

        /** 변동이나 체결이 이 봉이 끝난 뒤의 것인지 판단한다. */
        private boolean endsBefore(int day, LocalDateTime at) {
            return tradingDay != null ? day > tradingDay : !at.isBefore(until);
        }
    }

    /**
     * 봉 하나.
     *
     * @param startedAt 봉 시작 시각 (KST)
     * @param openPrice 시가 (원). 봉 시작 시점의 현재가
     * @param highPrice 고가 (원)
     * @param lowPrice 저가 (원)
     * @param closePrice 종가 (원). 봉이 끝날 때(진행 중이면 지금)의 현재가
     * @param volume 거래량 (주). 체결 수량 합
     */
    public record Candle(LocalDateTime startedAt, long openPrice, long highPrice, long lowPrice,
            long closePrice, long volume) {
    }
}
