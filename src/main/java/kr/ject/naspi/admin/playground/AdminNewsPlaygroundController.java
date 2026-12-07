package kr.ject.naspi.admin.playground;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import kr.ject.naspi.admin.AdminProfiles;
import kr.ject.naspi.contents.domain.NewsGenerator;
import kr.ject.naspi.contents.domain.NewsType;
import kr.ject.naspi.contents.domain.ReportNewsGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * 뉴스 생성 테스트 화면. 서비스와 같은 생성기({@link NewsGenerator}, {@link ReportNewsGenerator})를 호출하고
 * 결과·소요 시간을 보여준다. 이미지는 업로드 파일(data URL)이나 공개 URL로 첨부한다. DB에는 저장하지 않는다.
 */
@Controller
@Profile(AdminProfiles.ENABLED)
@RequestMapping("/admin/news-playground")
@RequiredArgsConstructor
class AdminNewsPlaygroundController {

    private static final int MAX_REPEAT = 5;

    private final NewsGenerator newsGenerator;
    private final ReportNewsGenerator reportNewsGenerator;

    @GetMapping
    String form(@RequestParam(defaultValue = "DISCLOSURE") NewsType type, Model model) {
        return render(model, type, DisclosureNewsForm.empty(), ReportNewsForm.empty(), null);
    }

    @PostMapping("/disclosure")
    String disclosure(@ModelAttribute DisclosureNewsForm form,
                      @RequestParam(name = "images", required = false) List<MultipartFile> images,
                      Model model) {
        List<NewsTrial> trials = run(form.repeat(), round -> timed(round,
                () -> newsGenerator.generate(
                        form.toSource(ImageInputs.toUrls(form.imageUrls(), images))),
                NewsTrial::of));
        model.addAttribute("imageCount", ImageInputs.count(form.imageUrls(), images));
        return render(model, NewsType.DISCLOSURE, form, ReportNewsForm.empty(), trials);
    }

    @PostMapping("/report")
    String report(@ModelAttribute ReportNewsForm form,
                  @RequestParam(name = "images", required = false) List<MultipartFile> images,
                  Model model) {
        List<NewsTrial> trials = run(form.repeat(), round -> timed(round,
                () -> reportNewsGenerator.generate(
                        form.toSource(ImageInputs.toUrls(form.imageUrls(), images))),
                NewsTrial::of));
        model.addAttribute("imageCount", ImageInputs.count(form.imageUrls(), images));
        return render(model, NewsType.REPORT, DisclosureNewsForm.empty(), form, trials);
    }

    private static List<NewsTrial> run(Integer repeat, IntFunction<NewsTrial> trial) {
        int count = repeat == null ? 1 : Math.clamp(repeat, 1, MAX_REPEAT);
        List<NewsTrial> trials = new ArrayList<>();
        for (int round = 1; round <= count; round++) {
            trials.add(trial.apply(round));
        }
        return trials;
    }

    /** 생성 한 번을 실행하고 걸린 시간과 함께 결과로 바꾼다. 입력 검증 실패 등 예외도 결과로 남긴다. */
    private static <R> NewsTrial timed(int round, Supplier<R> generate, TrialMapper<R> mapper) {
        long start = System.nanoTime();
        try {
            R result = generate.get();
            return mapper.map(round, elapsed(start), result);
        } catch (RuntimeException e) {
            return NewsTrial.error(round, elapsed(start), e);
        }
    }

    private static long elapsed(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static String render(Model model, NewsType type, DisclosureNewsForm disclosure,
                                 ReportNewsForm report, List<NewsTrial> trials) {
        model.addAttribute("type", type);
        model.addAttribute("disclosure", disclosure);
        model.addAttribute("report", report);
        model.addAttribute("maxRepeat", MAX_REPEAT);
        model.addAttribute("maxImages", ImageInputs.MAX_IMAGES);
        model.addAttribute("trials", trials);
        if (trials != null) {
            model.addAttribute("averageMillis", Math.round(trials.stream()
                    .mapToLong(NewsTrial::elapsedMillis).average().orElse(0)));
        }
        return "admin/news-playground";
    }

    @FunctionalInterface
    private interface TrialMapper<R> {

        NewsTrial map(int round, long elapsedMillis, R result);
    }
}
