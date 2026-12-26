package kr.ject.naspi.admin.league;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.LeagueTradingDay;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.league.application.TradingDayChangeUseCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 09:00을 기다리지 않고 리그를 다음 거래일로 넘기는 개발계 테스트 기능.
 *
 * <p>현재 거래일은 리그 시작 일시와 현재 시각으로 계산하므로 거래일을 마감하는 것만으로는 넘어가지 않는다. 그래서
 * 리그 일정과 이미 일어난 거래 기록을 현재 거래일이 끝날 만큼 일 단위로 앞당긴 뒤, 실제 09:00 전환과 같은
 * {@link TradingDayChangeUseCase}를 호출한다. 종료 시각은 바뀌지 않는다는 정책의 예외이며 운영에는 등록되지 않는다.
 *
 * <p>마지막 거래일이면 종료 시각이 지난 상태가 되고, 종료 처리는 매분 실행되는 리그 종료 스케줄러가 맡는다.
 */
@Slf4j
@Component
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
class AdminTradingDayChanger {

    /**
     * 함께 앞당기는 일시. 주문·체결은 차트와 봇의 최근 체결 집계가 거래일 구간과 맞아야 하고, 탈퇴 일시는 종료 시각
     * 이전 탈퇴인지 판정할 때 쓰이므로 포함한다. 값이 없는 일시는 그대로 비어 있다.
     */
    private static final List<String> SHIFT_UPDATES = List.of(
            """
            update League l set l.startedAt = timestampadd(day, :days, l.startedAt),
                l.endsAt = timestampadd(day, :days, l.endsAt)
            where l.id = :leagueId""",
            """
            update TradingDay d set d.startsAt = timestampadd(day, :days, d.startsAt),
                d.endsAt = timestampadd(day, :days, d.endsAt),
                d.closedAt = timestampadd(day, :days, d.closedAt)
            where d.leagueId = :leagueId""",
            """
            update Player p set p.withdrawnAt = timestampadd(day, :days, p.withdrawnAt)
            where p.leagueId = :leagueId""",
            """
            update Order o set o.orderedAt = timestampadd(day, :days, o.orderedAt),
                o.canceledAt = timestampadd(day, :days, o.canceledAt)
            where o.leagueId = :leagueId""",
            """
            update Trade t set t.executedAt = timestampadd(day, :days, t.executedAt)
            where t.leagueId = :leagueId""");

    private final LeagueTradingService leagueTradingService;
    private final LeagueQueryService leagueQueryService;
    private final TradingDayChangeUseCase tradingDayChangeUseCase;
    private final EntityManager em;
    private final Clock clock;

    /**
     * 리그를 다음 거래일로 넘긴다. 전환이 실패하면 앞당긴 일정도 함께 롤백된다.
     *
     * @param leagueId 리그 ID
     * @param expectedDay 화면에 보이던 현재 거래일. 실제와 다르면 전환하지 않아 중복 클릭으로 두 번 넘어가지 않는다
     * @return 전환 결과
     */
    @Transactional
    public TradingDayChangeResult changeToNextDay(long leagueId, int expectedDay) {
        // 주문·거래일 전환·리그 종료와 같은 리그 락
        leagueTradingService.lockForClosing(leagueId);
        LeagueTradingDay day = leagueQueryService.findCurrentTradingDay(leagueId).orElse(null);
        if (day == null) {
            return TradingDayChangeResult.NOT_STARTED;
        }
        if (day.dayNumber() != expectedDay) {
            return TradingDayChangeResult.DAY_MISMATCH;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int days = daysToPass(day.dayEndsAt(), now);
        if (days == 0) {
            return TradingDayChangeResult.ALREADY_ENDING;
        }

        shift(leagueId, -days);
        int changed = tradingDayChangeUseCase.change(leagueId, now);
        log.info("어드민에서 거래일을 전환했습니다. leagueId={}, fromDay={}, shiftedDays={}, changed={}",
                leagueId, expectedDay, days, changed);
        return expectedDay == day.totalDays()
                ? TradingDayChangeResult.ENDING : TradingDayChangeResult.CHANGED;
    }

    /** 거래일 종료 시각이 현재 이하가 되는 최소 일수. 00:00~09:00에 시작한 1일차는 24시간보다 길어 2일일 수 있다. */
    private static int daysToPass(LocalDateTime dayEndsAt, LocalDateTime now) {
        int days = 0;
        while (dayEndsAt.minusDays(days).isAfter(now)) {
            days++;
        }
        return days;
    }

    private void shift(long leagueId, int days) {
        em.flush();
        for (String update : SHIFT_UPDATES) {
            em.createQuery(update)
                    .setParameter("days", days)
                    .setParameter("leagueId", leagueId)
                    .executeUpdate();
        }
        // 잠글 때 읽은 리그가 남아 있으면 전환이 앞당기기 전 일정을 보므로 비운다
        em.clear();
    }
}
