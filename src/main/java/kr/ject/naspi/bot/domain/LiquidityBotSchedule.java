package kr.ject.naspi.bot.domain;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 유동성 봇 정기 실행 일정. 기준 시각으로부터 30분 간격이며 첫 실행은 기준 시각 30분 후다.
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "초기 주문 및 실행 일정"): 리그 시작 후 첫 거래일 전환 전까지는
 * 거래 개시 시각부터, 거래일 전환 이후에는 오전 9시부터 30분 후 첫 실행, 이후 30분 간격으로 실행한다.
 *
 * <p>서버 중단 등으로 지난 회차가 여럿이면 가장 최근 회차만 실행한다. 실행마다 그 시점의 체결과 자산으로 다시
 * 계산하므로 지난 회차를 모두 실행한 것과 결과가 같다.
 *
 * @param anchor 일정 기준 시각 (거래일 시작 시각. 1일차는 거래 개시 시각, KST)
 */
public record LiquidityBotSchedule(LocalDateTime anchor) {

    /** 실행 간격. */
    public static final Duration INTERVAL = Duration.ofMinutes(30);

    /**
     * 주어진 시각 이전(포함)의 가장 최근 실행 회차 시각을 구한다.
     *
     * @param now 기준 시각
     * @return 가장 최근 회차 시각. 첫 실행 시각 전이면 빈 값
     */
    public Optional<LocalDateTime> latestRunAt(LocalDateTime now) {
        long elapsed = Duration.between(anchor, now).toSeconds();
        long rounds = Math.floorDiv(elapsed, INTERVAL.toSeconds());
        if (elapsed < 0 || rounds < 1) {
            return Optional.empty();
        }
        return Optional.of(anchor.plus(INTERVAL.multipliedBy(rounds)));
    }
}
