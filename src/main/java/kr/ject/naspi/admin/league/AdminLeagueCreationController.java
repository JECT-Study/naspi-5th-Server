package kr.ject.naspi.admin.league;

import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.domain.League;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 회원을 골라 리그를 만드는 화면.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequestMapping("/admin/leagues/new")
@RequiredArgsConstructor
class AdminLeagueCreationController {

    private final AdminLeagueQuery leagueQuery;
    private final AdminLeagueCreator leagueCreator;

    @GetMapping
    String form(Model model) {
        return render(model, LeagueCreationForm.empty(), null);
    }

    /** 리그를 만들고 상세 화면으로 이동한다. 실패하면 입력을 유지한 채 이유를 보여준다. */
    @PostMapping
    String create(@RequestParam MultiValueMap<String, String> params, Model model) {
        LeagueCreationForm form = LeagueCreationForm.from(params);
        try {
            return "redirect:/admin/leagues/" + leagueCreator.create(form);
        } catch (NaspiBizException e) {
            return render(model, form, e.getMessage());
        }
    }

    private String render(Model model, LeagueCreationForm form, String error) {
        model.addAttribute("form", form);
        model.addAttribute("error", error);
        model.addAttribute("members", leagueQuery.memberOptions());
        model.addAttribute("maxPlayers", League.MAX_PLAYERS);
        model.addAttribute("minPlayers", League.MIN_PARTICIPANTS_TO_START);
        return "admin/league-new";
    }
}
