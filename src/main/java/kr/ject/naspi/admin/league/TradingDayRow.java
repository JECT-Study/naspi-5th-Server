package kr.ject.naspi.admin.league;

/**
 * 리그 상세의 거래일 한 행.
 *
 * @param dayNumber 일차
 * @param startsAt 시작 일시
 * @param endsAt 종료 일시
 * @param closedAt 마감 처리 일시 (마감 전이면 null)
 */
public record TradingDayRow(Long dayNumber, String startsAt, String endsAt, String closedAt) {
}
