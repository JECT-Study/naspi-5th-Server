package kr.ject.naspi.admin.playground;

import java.util.List;
import kr.ject.naspi.contents.domain.ReportNewsSource;

/**
 * 제보 뉴스 생성 테스트 입력. 업로드 이미지는 컨트롤러가 따로 받는다.
 *
 * @param stockName 종목 이름
 * @param reporterName 제보자 이름
 * @param body 제보 본문
 * @param imageUrls 공개 이미지 URL (한 줄에 하나)
 * @param repeat 반복 횟수
 * @param forced 강제 생성 여부. 선택하지 않으면 null
 */
public record ReportNewsForm(String stockName, String reporterName, String body,
                             String imageUrls, Integer repeat, Boolean forced) {

    static ReportNewsForm empty() {
        return new ReportNewsForm(null, null, null, null, 1, null);
    }

    ReportNewsSource toSource(List<String> images) {
        return new ReportNewsSource(stockName, reporterName, body, images,
                Boolean.TRUE.equals(forced));
    }
}
