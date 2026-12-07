package kr.ject.naspi.admin.support;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 페이지 이동 링크에 붙일 검색 조건 쿼리 스트링을 만든다.
 */
public final class PageLinks {

    private PageLinks() {
    }

    /**
     * 현재 요청의 검색 조건을 {@code page}를 뺀 쿼리 스트링으로 만든다. 뒤에 바로 {@code page=}를 붙이도록 값이 있으면
     * {@code &}로 끝난다.
     *
     * @param request 현재 요청
     * @return 쿼리 스트링 (예: {@code name=a&status=WAITING&}). 조건이 없으면 빈 문자열
     */
    public static String queryWithoutPage(HttpServletRequest request) {
        StringBuilder query = new StringBuilder();
        request.getParameterMap().forEach((name, values) -> {
            if ("page".equals(name)) {
                return;
            }
            for (String value : values) {
                if (!value.isBlank()) {
                    query.append(encode(name)).append('=').append(encode(value)).append('&');
                }
            }
        });
        return query.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
