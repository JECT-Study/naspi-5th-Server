package kr.ject.naspi.admin.league;

import jakarta.servlet.http.HttpServletRequest;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.PageLinks;
import kr.ject.naspi.league.domain.LeagueStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 리그 목록·상세 화면.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequestMapping("/admin/leagues")
@RequiredArgsConstructor
class AdminLeagueController {

    private final AdminLeagueQuery leagueQuery;

    @GetMapping
    String list(@ModelAttribute("search") LeagueSearch search,
                @RequestParam(defaultValue = "0") int page,
                HttpServletRequest request, Model model) {
        model.addAttribute("page", leagueQuery.search(search, page));
        model.addAttribute("statuses", LeagueStatus.values());
        model.addAttribute("sorts", LeagueSort.values());
        model.addAttribute("pageQuery", PageLinks.queryWithoutPage(request));
        return "admin/leagues";
    }

    @GetMapping("/{leagueId}")
    String detail(@PathVariable long leagueId, Model model) {
        model.addAttribute("leagueId", leagueId);
        model.addAttribute("league", leagueQuery.find(leagueId).orElse(null));
        model.addAttribute("players", leagueQuery.players(leagueId));
        model.addAttribute("tradingDays", leagueQuery.tradingDays(leagueId));
        return "admin/league-detail";
    }
}
