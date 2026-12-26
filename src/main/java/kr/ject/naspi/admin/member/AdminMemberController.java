package kr.ject.naspi.admin.member;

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
 * 회원 목록·상세 화면.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequestMapping("/admin/members")
@RequiredArgsConstructor
class AdminMemberController {

    private final AdminMemberQuery memberQuery;

    @GetMapping
    String list(@ModelAttribute("search") MemberSearch search,
                @RequestParam(defaultValue = "0") int page,
                HttpServletRequest request, Model model) {
        model.addAttribute("page", memberQuery.search(search, page));
        model.addAttribute("leagueStatuses", LeagueStatus.values());
        model.addAttribute("pageQuery", PageLinks.queryWithoutPage(request));
        return "admin/members";
    }

    @GetMapping("/{memberId}")
    String detail(@PathVariable long memberId, Model model) {
        model.addAttribute("memberId", memberId);
        model.addAttribute("member", memberQuery.find(memberId).orElse(null));
        model.addAttribute("leagues", memberQuery.leagues(memberId));
        return "admin/member-detail";
    }
}
