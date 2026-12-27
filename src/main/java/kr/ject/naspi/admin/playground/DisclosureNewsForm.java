package kr.ject.naspi.admin.playground;

import java.util.Arrays;
import java.util.List;
import kr.ject.naspi.contents.domain.NewsSource;

/**
 * 공시 기반 뉴스 생성 테스트 입력. 업로드 이미지는 컨트롤러가 따로 받는다.
 *
 * @param stockName 종목 이름
 * @param title 공시 제목
 * @param body 공시 본문
 * @param pastSummaries 같은 종목의 과거 공시 요약 (한 줄에 하나)
 * @param imageUrls 공개 이미지 URL (한 줄에 하나)
 * @param repeat 반복 횟수
 * @param forced 강제 생성 여부. 선택하지 않으면 null
 */
public record DisclosureNewsForm(String stockName, String title, String body,
                                 String pastSummaries, String imageUrls, Integer repeat,
                                 Boolean forced) {

    static DisclosureNewsForm empty() {
        return new DisclosureNewsForm(null, null, null, null, null, 1, null);
    }

    NewsSource toSource(List<String> images) {
        return new NewsSource(stockName, title, body, images, lines(pastSummaries),
                Boolean.TRUE.equals(forced));
    }

    private static List<String> lines(String text) {
        if (text == null) {
            return List.of();
        }
        return Arrays.stream(text.split("\\R")).map(String::trim)
                .filter(line -> !line.isEmpty()).toList();
    }
}
