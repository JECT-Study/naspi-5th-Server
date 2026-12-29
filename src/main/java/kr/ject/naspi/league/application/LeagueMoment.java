package kr.ject.naspi.league.application;

import java.time.LocalDateTime;

/**
 * 진행 중인 리그의 처리 시각.
 *
 * @param at 리그 락을 잡은 뒤의 시각
 * @param dayNumber 그 시각의 거래일 번호 (1~7). 종료 시각 이후 종료 처리 전이면 7
 */
public record LeagueMoment(LocalDateTime at, int dayNumber) {
}
