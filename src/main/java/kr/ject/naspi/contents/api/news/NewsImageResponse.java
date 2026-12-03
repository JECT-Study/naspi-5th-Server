package kr.ject.naspi.contents.api.news;

import java.time.LocalDateTime;
import kr.ject.naspi.contents.application.ImageUrl;

/**
 * 제보 뉴스 이미지. 서명 URL은 만료 전까지만 열 수 있다.
 *
 * @param imageId 이미지 ID
 * @param signedUrl 서명 URL
 * @param expiresAt 서명 URL 만료 일시 (KST). 지나면 URL이 403을 돌려주므로 뉴스를 다시 조회해 새 URL을 받는다
 */
public record NewsImageResponse(long imageId, String signedUrl, LocalDateTime expiresAt) {

    static NewsImageResponse from(ImageUrl url) {
        return new NewsImageResponse(url.imageId(), url.signedUrl(), url.expiresAt());
    }
}
