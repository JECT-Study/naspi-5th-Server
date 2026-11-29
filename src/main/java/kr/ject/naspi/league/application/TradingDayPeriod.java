package kr.ject.naspi.league.application;

import java.time.LocalDateTime;

/**
 * 시작된 리그의 거래일 하나의 구간. 1일차는 리그 시작 일시부터, 이후는 09:00 KST부터 시작하고 마지막 거래일은
 * 리그 종료 시각에 끝난다.
 *
 * @param dayNumber 거래일 번호 (1~7)
 * @param startsAt 시작 일시 (KST, 포함)
 * @param endsAt 종료 일시 (KST, 미포함)
 */
public record TradingDayPeriod(int dayNumber, LocalDateTime startsAt, LocalDateTime endsAt) {
}
