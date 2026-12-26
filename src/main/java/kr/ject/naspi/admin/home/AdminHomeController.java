package kr.ject.naspi.admin.home;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.Rows;
import kr.ject.naspi.league.domain.LeagueStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 어드민 첫 화면. 회원·리그(상태별)·뉴스·공시 수를 보여준다.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
class AdminHomeController {

    private static final String COUNT_SELECT = """
            select (select count(*) from member) as member_count,
                   (select count(*) from news) as news_count,
                   (select count(*) from disclosure) as disclosure_count
            """;

    private final EntityManager em;

    /** 로그인 창이 {@code /admin/} 아래에서 뜨도록 보낸다 ({@code AdminSecurityConfig} 참고). */
    @GetMapping("/admin")
    String redirectToHome() {
        return "redirect:/admin/";
    }

    @GetMapping("/admin/")
    @Transactional(readOnly = true)
    String home(Model model) {
        Tuple counts = (Tuple) em.createNativeQuery(COUNT_SELECT, Tuple.class).getSingleResult();
        model.addAttribute("memberCount", Rows.longValue(counts, "member_count"));
        model.addAttribute("newsCount", Rows.longValue(counts, "news_count"));
        model.addAttribute("disclosureCount", Rows.longValue(counts, "disclosure_count"));
        model.addAttribute("leagueCounts", leagueCounts());
        return "admin/index";
    }

    private Map<String, Long> leagueCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (LeagueStatus status : LeagueStatus.values()) {
            counts.put(status.name(), 0L);
        }
        @SuppressWarnings("unchecked")
        List<Tuple> rows = em.createNativeQuery(
                "select status as status, count(*) as league_count from league group by status",
                Tuple.class).getResultList();
        for (Tuple row : rows) {
            counts.put(Rows.text(row, "status"), Rows.longValue(row, "league_count"));
        }
        return counts;
    }
}
