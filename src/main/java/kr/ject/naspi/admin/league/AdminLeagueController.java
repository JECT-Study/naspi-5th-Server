package kr.ject.naspi.admin.league;

import jakarta.servlet.http.HttpServletRequest;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.PageLinks;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.domain.LeagueStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 리그 목록·상세 화면과 거래일 강제 전환.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequestMapping("/admin/leagues")
@RequiredArgsConstructor
class AdminLeagueController {

    private final AdminLeagueQuery leagueQuery;
    private final AdminTradingDayChanger tradingDayChanger;
    private final LeagueQueryService leagueQueryService;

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
    String detail(@PathVariable long leagueId,
                  @RequestParam(required = false) TradingDayChangeResult result, Model model) {
        LeagueRow league = leagueQuery.find(leagueId).orElse(null);
        model.addAttribute("leagueId", leagueId);
        model.addAttribute("league", league);
        model.addAttribute("players", leagueQuery.players(leagueId));
        model.addAttribute("tradingDays", leagueQuery.tradingDays(leagueId));
        // 진행 중인 리그에서만 값이 있고, 그때만 전환 버튼을 보여준다
        model.addAttribute("currentDay",
                league == null || !LeagueStatus.STARTED.name().equals(league.status()) ? null
                        : leagueQueryService.findCurrentTradingDay(leagueId).orElse(null));
        model.addAttribute("result", result);
        return "admin/league-detail";
    }

    /** 다음 거래일로 전환하고 상세 화면으로 돌아간다. 새로고침해도 다시 전환되지 않는다. */
    @PostMapping("/{leagueId}/next-trading-day")
    String nextTradingDay(@PathVariable long leagueId, @RequestParam int currentDay) {
        TradingDayChangeResult result = tradingDayChanger.changeToNextDay(leagueId, currentDay);
        return "redirect:/admin/leagues/" + leagueId + "?result=" + result.name();
    }
}
