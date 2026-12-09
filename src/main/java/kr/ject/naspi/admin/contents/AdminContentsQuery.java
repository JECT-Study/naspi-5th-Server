package kr.ject.naspi.admin.contents;

import static kr.ject.naspi.admin.support.Rows.dateTime;
import static kr.ject.naspi.admin.support.Rows.longValue;
import static kr.ject.naspi.admin.support.Rows.text;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.util.Optional;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.AdminPage;
import kr.ject.naspi.admin.support.NativeSql;
import kr.ject.naspi.contents.domain.ReportNewsGenerationResult;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그와 무관하게 모든 뉴스·공시를 조회한다 (네이티브 SQL, 읽기 전용).
 */
@Component
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
@Transactional(readOnly = true)
class AdminContentsQuery {

    private static final String NEWS_SELECT = """
            select n.id as id, n.league_id as league_id, l.name as league_name,
                   s.name as stock_name, n.news_type as news_type, n.sentiment as sentiment,
                   n.title as title, n.body as body, n.status as status,
                   n.trading_day as trading_day, n.disclosure_id as disclosure_id,
                   n.report_id as report_id, n.created_at as created_at,
                   n.published_at as published_at, nd.ai_skip_reason as ai_skip_reason
            from news n
            join league l on l.id = n.league_id
            left join stock s on s.id = n.stock_id
            left join disclosure nd on nd.id = n.disclosure_id
            """;

    private static final String DISCLOSURE_SELECT = """
            select d.id as id, d.league_id as league_id, l.name as league_name,
                   s.name as stock_name, am.name as author_name, d.title as title,
                   d.body as body, d.status as status, d.trading_day as trading_day,
                   d.ai_summary as ai_summary, d.ai_skip_reason as ai_skip_reason,
                   d.created_at as created_at
            from disclosure d
            join league l on l.id = d.league_id
            left join stock s on s.id = d.stock_id
            left join player ap on ap.id = d.author_player_id
            left join member am on am.id = ap.member_id
            """;

    private static final String REPORT_SELECT = """
            select r.id as id, r.reporter_player_id as reporter_player_id,
                   rp.member_id as reporter_member_id, rm.name as reporter_name,
                   r.body as body, r.trading_day as trading_day, r.created_at as created_at
            from report r
            left join player rp on rp.id = r.reporter_player_id
            left join member rm on rm.id = rp.member_id
            """;

    private final EntityManager em;

    AdminPage<NewsRow> searchNews(NewsSearch search, int page) {
        return new NativeSql()
                .contains("(lower(n.title) like :keyword or lower(n.body) like :keyword)",
                        "keyword", search.keyword())
                .eq("n.id = :newsId", "newsId", search.newsId())
                .eq("n.league_id = :leagueId", "leagueId", search.leagueId())
                .contains("lower(l.name) like :leagueName", "leagueName", search.leagueName())
                .contains("lower(s.name) like :stockName", "stockName", search.stockName())
                .eq("n.disclosure_id = :disclosureId", "disclosureId", search.disclosureId())
                .eq("n.news_type = :type", "type", search.typeName())
                .eq("n.sentiment = :sentiment", "sentiment", search.sentimentName())
                .in("n.status", "statuses", search.statusNames())
                .eq("n.trading_day = :tradingDay", "tradingDay", search.tradingDay())
                .dateFrom("n.created_at", "createdFrom", search.createdFrom())
                .dateTo("n.created_at", "createdTo", search.createdTo())
                .page(em, NEWS_SELECT, "order by n.id desc", page, AdminContentsQuery::toNews);
    }

    AdminPage<DisclosureRow> searchDisclosures(DisclosureSearch search, int page) {
        return new NativeSql()
                .contains("(lower(d.title) like :keyword or lower(d.body) like :keyword"
                        + " or lower(d.ai_summary) like :keyword)", "keyword", search.keyword())
                .eq("d.id = :disclosureId", "disclosureId", search.disclosureId())
                .eq("d.league_id = :leagueId", "leagueId", search.leagueId())
                .contains("lower(l.name) like :leagueName", "leagueName", search.leagueName())
                .contains("lower(s.name) like :stockName", "stockName", search.stockName())
                .contains("lower(am.name) like :authorName", "authorName", search.authorName())
                .eq("d.status = :status", "status", search.statusName())
                .eq("d.trading_day = :tradingDay", "tradingDay", search.tradingDay())
                .dateFrom("d.created_at", "createdFrom", search.createdFrom())
                .dateTo("d.created_at", "createdTo", search.createdTo())
                .page(em, DISCLOSURE_SELECT, "order by d.id desc", page,
                        AdminContentsQuery::toDisclosure);
    }

    Optional<NewsRow> findNews(long newsId) {
        return new NativeSql()
                .eq("n.id = :newsId", "newsId", newsId)
                .list(em, NEWS_SELECT, "", AdminContentsQuery::toNews)
                .stream().findFirst();
    }

    Optional<DisclosureRow> findDisclosure(long disclosureId) {
        return new NativeSql()
                .eq("d.id = :disclosureId", "disclosureId", disclosureId)
                .list(em, DISCLOSURE_SELECT, "", AdminContentsQuery::toDisclosure)
                .stream().findFirst();
    }

    Optional<ReportRow> findReport(long reportId) {
        return new NativeSql()
                .eq("r.id = :reportId", "reportId", reportId)
                .list(em, REPORT_SELECT, "", AdminContentsQuery::toReport)
                .stream().findFirst();
    }

    private static NewsRow toNews(Tuple row) {
        String status = text(row, "status");
        Long reportId = longValue(row, "report_id");
        String skipReason = null;
        if ("SKIPPED".equals(status)) {
            // 제보 뉴스 미생성 사유는 저장하지 않고 고정값이다
            skipReason = reportId != null ? ReportNewsGenerationResult.Skipped.REASON
                    : text(row, "ai_skip_reason");
        }
        return new NewsRow(longValue(row, "id"), longValue(row, "league_id"),
                text(row, "league_name"), text(row, "stock_name"), text(row, "news_type"),
                text(row, "sentiment"), text(row, "title"), text(row, "body"), status,
                longValue(row, "trading_day"), longValue(row, "disclosure_id"), reportId,
                dateTime(row, "created_at"), dateTime(row, "published_at"), skipReason);
    }

    private static DisclosureRow toDisclosure(Tuple row) {
        return new DisclosureRow(longValue(row, "id"), longValue(row, "league_id"),
                text(row, "league_name"), text(row, "stock_name"), text(row, "author_name"),
                text(row, "title"), text(row, "body"), text(row, "status"),
                longValue(row, "trading_day"), text(row, "ai_summary"),
                text(row, "ai_skip_reason"), dateTime(row, "created_at"));
    }

    private static ReportRow toReport(Tuple row) {
        return new ReportRow(longValue(row, "id"), longValue(row, "reporter_player_id"),
                longValue(row, "reporter_member_id"), text(row, "reporter_name"),
                text(row, "body"), longValue(row, "trading_day"), dateTime(row, "created_at"));
    }
}
