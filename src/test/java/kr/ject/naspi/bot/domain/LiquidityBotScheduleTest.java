package kr.ject.naspi.bot.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiquidityBotScheduleTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 15, 10, 0, 7);
    private final LiquidityBotSchedule schedule = new LiquidityBotSchedule(START);

    @Test
    @DisplayName("거래 개시 시각부터 30분 후 첫 실행이다")
    void firstRunIs30MinutesAfterStart() {
        assertThat(schedule.latestRunAt(START)).isEmpty();
        assertThat(schedule.latestRunAt(START.plusMinutes(29).plusSeconds(59))).isEmpty();
        assertThat(schedule.latestRunAt(START.plusMinutes(30)))
                .contains(START.plusMinutes(30));
    }

    @Test
    @DisplayName("첫 실행 이후 30분 간격으로 실행한다")
    void runsEvery30Minutes() {
        assertThat(schedule.latestRunAt(START.plusMinutes(59).plusSeconds(59)))
                .contains(START.plusMinutes(30));
        assertThat(schedule.latestRunAt(START.plusMinutes(60)))
                .contains(START.plusMinutes(60));
    }

    @Test
    @DisplayName("밀린 실행은 가장 최근 회차 1회로 합친다")
    void mergesMissedRuns() {
        assertThat(schedule.latestRunAt(START.plusHours(3).plusMinutes(10)))
                .contains(START.plusHours(3));
    }
}
