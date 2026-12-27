package kr.ject.naspi.admin.playground;

import kr.ject.naspi.common.text.TextLength;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.ReportNewsGenerationResult;

/**
 * 뉴스 생성 테스트 한 회차의 결과.
 *
 * @param round 회차 (1부터)
 * @param elapsedMillis 생성에 걸린 시간 (ms)
 * @param outcome 결과 (GENERATED, SKIPPED, FAILED, ERROR)
 * @param title 제목
 * @param body 본문
 * @param sentiment 호재·악재
 * @param sentimentPercent 호재·악재 강도 (0~100%)
 * @param summary 공시 요약 (공시 기반만)
 * @param reason 생략·실패 사유, 예외 메시지
 */
public record NewsTrial(int round, long elapsedMillis, String outcome, String title, String body,
                        String sentiment, Integer sentimentPercent, String summary,
                        String reason) {

    static NewsTrial of(int round, long elapsedMillis, NewsGenerationResult result) {
        return switch (result) {
            case NewsGenerationResult.Generated generated -> new NewsTrial(round, elapsedMillis,
                    "GENERATED", generated.title(), generated.body(),
                    generated.sentiment().name(), generated.sentimentPercent(),
                    generated.summary(), null);
            case NewsGenerationResult.Skipped skipped -> new NewsTrial(round, elapsedMillis,
                    "SKIPPED", null, null, null, null, null, skipped.reason());
            case NewsGenerationResult.Failed failed -> new NewsTrial(round, elapsedMillis,
                    "FAILED", null, null, null, null, null, failed.reason());
        };
    }

    static NewsTrial of(int round, long elapsedMillis, ReportNewsGenerationResult result) {
        return switch (result) {
            case ReportNewsGenerationResult.Generated generated -> new NewsTrial(round,
                    elapsedMillis, "GENERATED", generated.title(), generated.body(),
                    generated.sentiment().name(), generated.sentimentPercent(), null, null);
            case ReportNewsGenerationResult.Skipped skipped -> new NewsTrial(round,
                    elapsedMillis, "SKIPPED", null, null, null, null, null, null);
            case ReportNewsGenerationResult.Failed failed -> new NewsTrial(round, elapsedMillis,
                    "FAILED", null, null, null, null, null, failed.reason());
        };
    }

    static NewsTrial error(int round, long elapsedMillis, RuntimeException e) {
        return new NewsTrial(round, elapsedMillis, "ERROR", null, null, null, null, null,
                e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    public Integer titleLength() {
        return title == null ? null : TextLength.count(title);
    }

    public Integer bodyLength() {
        return body == null ? null : TextLength.count(body);
    }
}
