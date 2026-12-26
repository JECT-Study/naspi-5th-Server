package kr.ject.naspi.admin.playground;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/**
 * 뉴스 생성 테스트에 첨부한 이미지를 생성기에 넘길 URL 목록으로 바꾼다.
 *
 * <p>업로드한 파일은 data URL({@code data:image/png;base64,...})로 바꾼다. 로컬 이미지 저장소 URL(localhost)은
 * AI 제공자가 내려받을 수 없기 때문이다. 공개 URL은 그대로 넘긴다.
 */
final class ImageInputs {

    /** 공시·제보 한 건에 첨부할 수 있는 이미지 수. */
    static final int MAX_IMAGES = 4;

    private ImageInputs() {
    }

    /**
     * 공개 URL과 업로드 파일을 합쳐 URL 목록을 만든다.
     *
     * @param urlLines 공개 이미지 URL (한 줄에 하나)
     * @param files 업로드 파일. 비어 있는 파일 칸은 건너뛴다
     * @return 이미지 URL 목록 (공개 URL 다음 업로드 파일 순)
     * @throws IllegalArgumentException 이미지가 아닌 파일이 있거나 최대 개수를 넘은 경우
     */
    static List<String> toUrls(String urlLines, List<MultipartFile> files) {
        List<String> urls = new ArrayList<>(lines(urlLines));
        for (MultipartFile file : uploaded(files)) {
            urls.add(toDataUrl(file));
        }
        if (urls.size() > MAX_IMAGES) {
            throw new IllegalArgumentException(
                    "이미지는 최대 %d장입니다: %d장".formatted(MAX_IMAGES, urls.size()));
        }
        return urls;
    }

    static int count(String urlLines, List<MultipartFile> files) {
        return lines(urlLines).size() + uploaded(files).size();
    }

    private static List<MultipartFile> uploaded(List<MultipartFile> files) {
        return files == null ? List.of() : files.stream().filter(file -> !file.isEmpty()).toList();
    }

    private static String toDataUrl(MultipartFile file) {
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException(
                    "이미지 파일이 아닙니다: " + file.getOriginalFilename());
        }
        try {
            return "data:" + contentType + ";base64,"
                    + Base64.getEncoder().encodeToString(file.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> lines(String text) {
        if (text == null) {
            return List.of();
        }
        return Arrays.stream(text.split("\\R")).map(String::trim)
                .filter(line -> !line.isEmpty()).toList();
    }
}
