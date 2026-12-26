package kr.ject.naspi.admin.contents;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.admin.support.PageLinks;
import kr.ject.naspi.contents.application.ImageService;
import kr.ject.naspi.contents.application.ImageUrl;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 리그와 무관한 전체 뉴스·공시 목록·상세 화면. 상세는 첨부 이미지를 서명 URL로 보여준다.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequiredArgsConstructor
class AdminContentsController {

    private final AdminContentsQuery contentsQuery;
    private final ImageService imageService;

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

    @GetMapping("/admin/news/{newsId}")
    String newsDetail(@PathVariable long newsId, Model model) {
        NewsRow news = contentsQuery.findNews(newsId).orElse(null);
        model.addAttribute("newsId", newsId);
        model.addAttribute("news", news);
        model.addAttribute("report", news == null || news.reportId() == null ? null
                : contentsQuery.findReport(news.reportId()).orElse(null));
        model.addAttribute("images", sourceImages(news));
        return "admin/news-detail";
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

    @GetMapping("/admin/disclosures/{disclosureId}")
    String disclosureDetail(@PathVariable long disclosureId, Model model) {
        DisclosureRow disclosure = contentsQuery.findDisclosure(disclosureId).orElse(null);
        model.addAttribute("disclosureId", disclosureId);
        model.addAttribute("disclosure", disclosure);
        model.addAttribute("images",
                disclosure == null ? List.of() : imageService.issueUrls(disclosureId));
        return "admin/disclosure-detail";
    }

    /** 뉴스 원본(공시 또는 제보)에 첨부된 이미지. */
    private List<ImageUrl> sourceImages(NewsRow news) {
        if (news == null) {
            return List.of();
        }
        if (news.reportId() != null) {
            return imageService.issueReportUrls(news.reportId());
        }
        if (news.disclosureId() != null) {
            return imageService.issueUrls(news.disclosureId());
        }
        return List.of();
    }
}
