package kr.ject.naspi.admin.contents;

import jakarta.servlet.http.HttpServletRequest;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.PageLinks;
import kr.ject.naspi.contents.domain.DisclosureStatus;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsStatus;
import kr.ject.naspi.contents.domain.NewsType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 리그와 무관한 전체 뉴스·공시 목록 화면.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
class AdminContentsController {

    private final AdminContentsQuery contentsQuery;

    @GetMapping("/admin/news")
    String news(@ModelAttribute("search") NewsSearch search,
                @RequestParam(defaultValue = "0") int page,
                HttpServletRequest request, Model model) {
        model.addAttribute("page", contentsQuery.searchNews(search, page));
        model.addAttribute("types", NewsType.values());
        model.addAttribute("sentiments", NewsSentiment.values());
        model.addAttribute("statuses", NewsStatus.values());
        model.addAttribute("pageQuery", PageLinks.queryWithoutPage(request));
        return "admin/news";
    }

    @GetMapping("/admin/disclosures")
    String disclosures(@ModelAttribute("search") DisclosureSearch search,
                       @RequestParam(defaultValue = "0") int page,
                       HttpServletRequest request, Model model) {
        model.addAttribute("page", contentsQuery.searchDisclosures(search, page));
        model.addAttribute("statuses", DisclosureStatus.values());
        model.addAttribute("pageQuery", PageLinks.queryWithoutPage(request));
        return "admin/disclosures";
    }
}
