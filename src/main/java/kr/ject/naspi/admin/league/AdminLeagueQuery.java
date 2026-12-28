package kr.ject.naspi.admin.league;

import static kr.ject.naspi.admin.support.Rows.bool;
import static kr.ject.naspi.admin.support.Rows.dateTime;
import static kr.ject.naspi.admin.support.Rows.longValue;
import static kr.ject.naspi.admin.support.Rows.text;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.util.List;
import java.util.Optional;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.AdminPage;
import kr.ject.naspi.admin.support.NativeSql;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그·플레이어·거래일 조회 (네이티브 SQL, 읽기 전용).
 */
@Component
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
@Transactional(readOnly = true)
class AdminLeagueQuery {

    private static final String LEAGUE_SELECT = """
            select l.id as id, l.name as name, l.status as status,
                   l.invite_code as invite_code, l.created_at as created_at,
                   l.started_at as started_at, l.ends_at as ends_at, hm.name as host_name,
                   (select count(*) from player p where p.league_id = l.id
                        and p.type = 'NORMAL' and p.listed = true) as listed_count,
                   (select count(*) from player p where p.league_id = l.id
                        and p.type = 'NORMAL' and p.listed = false) as waiting_count
            from league l
            left join player hp on hp.id = l.host_player_id
            left join member hm on hm.id = hp.member_id
            """;

    private static final String PLAYER_SELECT = """
            select p.id as id, p.type as type, p.member_id as member_id, m.name as member_name,
                   s.name as stock_name, p.listed as listed, p.joined_at as joined_at,
                   p.listed_at as listed_at, p.withdrawn_at as withdrawn_at
            from player p
            left join member m on m.id = p.member_id
            left join stock s on s.lister_player_id = p.id
            """;

    private static final String TRADING_DAY_SELECT = """
            select t.day_number as day_number, t.starts_at as starts_at, t.ends_at as ends_at,
                   t.closed_at as closed_at
            from trading_day t
            """;

    private static final String MEMBER_OPTION_SELECT = """
            select m.id as id, m.name as name,
                   (select count(*) from player p join league l on l.id = p.league_id
                    where p.member_id = m.id
                        and l.status in ('WAITING', 'STARTED')) as ongoing_count
            from member m
            """;

    private static final String MEMBER_NAME_CONDITION = """
            exists (select 1 from player mp join member mm on mm.id = mp.member_id
                    where mp.league_id = l.id and lower(mm.name) like :memberName)""";

    private final EntityManager em;

    AdminPage<LeagueRow> search(LeagueSearch search, int page) {
        return new NativeSql()
                .eq("l.id = :leagueId", "leagueId", search.leagueId())
                .contains("lower(l.name) like :name", "name", search.name())
                .contains("lower(l.invite_code) like :inviteCode", "inviteCode",
                        search.inviteCode())
                .in("l.status", "statuses", search.statusNames())
                .contains(MEMBER_NAME_CONDITION, "memberName", search.memberName())
                .dateFrom("l.created_at", "createdFrom", search.createdFrom())
                .dateTo("l.created_at", "createdTo", search.createdTo())
                .dateFrom("l.started_at", "startedFrom", search.startedFrom())
                .dateTo("l.started_at", "startedTo", search.startedTo())
                .dateFrom("l.ends_at", "endsFrom", search.endsFrom())
                .dateTo("l.ends_at", "endsTo", search.endsTo())
                .page(em, LEAGUE_SELECT, search.sortOrDefault().orderBy(), page,
                        AdminLeagueQuery::toLeague);
    }

    Optional<LeagueRow> find(long leagueId) {
        return new NativeSql()
                .eq("l.id = :leagueId", "leagueId", leagueId)
                .list(em, LEAGUE_SELECT, "", AdminLeagueQuery::toLeague)
                .stream().findFirst();
    }

    List<PlayerRow> players(long leagueId) {
        return new NativeSql()
                .eq("p.league_id = :leagueId", "leagueId", leagueId)
                .list(em, PLAYER_SELECT, "order by p.id", AdminLeagueQuery::toPlayer);
    }

    List<TradingDayRow> tradingDays(long leagueId) {
        return new NativeSql()
                .eq("t.league_id = :leagueId", "leagueId", leagueId)
                .list(em, TRADING_DAY_SELECT, "order by t.day_number",
                        AdminLeagueQuery::toTradingDay);
    }

    /** 리그 생성 화면에서 고를 전체 회원. 최근 가입한 순서다. */
    List<MemberOption> memberOptions() {
        return new NativeSql().list(em, MEMBER_OPTION_SELECT, "order by m.id desc",
                row -> new MemberOption(longValue(row, "id"), text(row, "name"),
                        longValue(row, "ongoing_count")));
    }

    private static LeagueRow toLeague(Tuple row) {
        return new LeagueRow(longValue(row, "id"), text(row, "name"), text(row, "status"),
                text(row, "invite_code"), text(row, "host_name"),
                longValue(row, "listed_count"), longValue(row, "waiting_count"),
                dateTime(row, "created_at"), dateTime(row, "started_at"),
                dateTime(row, "ends_at"));
    }

    private static PlayerRow toPlayer(Tuple row) {
        return new PlayerRow(longValue(row, "id"), text(row, "type"),
                longValue(row, "member_id"), text(row, "member_name"), text(row, "stock_name"),
                bool(row, "listed"), dateTime(row, "joined_at"), dateTime(row, "listed_at"),
                dateTime(row, "withdrawn_at"));
    }

    private static TradingDayRow toTradingDay(Tuple row) {
        return new TradingDayRow(longValue(row, "day_number"), dateTime(row, "starts_at"),
                dateTime(row, "ends_at"), dateTime(row, "closed_at"));
    }
}
