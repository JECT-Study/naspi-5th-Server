package kr.ject.naspi.admin.member;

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
 * 회원·회원의 참여 리그 조회 (네이티브 SQL, 읽기 전용). 이름 외의 개인정보 컬럼은 읽지 않는다.
 */
@Component
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
@Transactional(readOnly = true)
class AdminMemberQuery {

    private static final String MEMBER_SELECT = """
            select m.id as id, m.name as name, m.joined_at as joined_at,
                   (select count(*) from player p where p.member_id = m.id) as league_count
            from member m
            """;

    private static final String MEMBER_LEAGUE_SELECT = """
            select l.id as league_id, l.name as league_name, l.status as league_status,
                   p.id as player_id, p.listed as listed, p.joined_at as joined_at
            from player p
            join league l on l.id = p.league_id
            """;

    private static final String LEAGUE_ID_CONDITION = """
            exists (select 1 from player lp
                    where lp.member_id = m.id and lp.league_id = :leagueId)""";

    private static final String LEAGUE_STATUS_CONDITION = """
            exists (select 1 from player sp join league sl on sl.id = sp.league_id
                    where sp.member_id = m.id and sl.status = :leagueStatus)""";

    private final EntityManager em;

    AdminPage<MemberRow> search(MemberSearch search, int page) {
        return new NativeSql()
                .eq("m.id = :memberId", "memberId", search.memberId())
                .contains("lower(m.name) like :name", "name", search.name())
                .dateFrom("m.joined_at", "joinedFrom", search.joinedFrom())
                .dateTo("m.joined_at", "joinedTo", search.joinedTo())
                .eq(LEAGUE_ID_CONDITION, "leagueId", search.leagueId())
                .eq(LEAGUE_STATUS_CONDITION, "leagueStatus", search.leagueStatusName())
                .page(em, MEMBER_SELECT, "order by m.id desc", page, AdminMemberQuery::toMember);
    }

    Optional<MemberRow> find(long memberId) {
        return new NativeSql()
                .eq("m.id = :memberId", "memberId", memberId)
                .list(em, MEMBER_SELECT, "", AdminMemberQuery::toMember)
                .stream().findFirst();
    }

    List<MemberLeagueRow> leagues(long memberId) {
        return new NativeSql()
                .eq("p.member_id = :memberId", "memberId", memberId)
                .list(em, MEMBER_LEAGUE_SELECT, "order by p.joined_at desc",
                        AdminMemberQuery::toMemberLeague);
    }

    private static MemberRow toMember(Tuple row) {
        return new MemberRow(longValue(row, "id"), text(row, "name"),
                dateTime(row, "joined_at"), longValue(row, "league_count"));
    }

    private static MemberLeagueRow toMemberLeague(Tuple row) {
        return new MemberLeagueRow(longValue(row, "league_id"), text(row, "league_name"),
                text(row, "league_status"), longValue(row, "player_id"), bool(row, "listed"),
                dateTime(row, "joined_at"));
    }
}
