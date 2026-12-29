package kr.ject.naspi.websocket.application.topic.alert;

import kr.ject.naspi.contents.application.NewsGenerationCompleted;
import kr.ject.naspi.contents.application.NewsGenerationType;
import kr.ject.naspi.websocket.api.response.alert.AlertResponse;
import kr.ject.naspi.websocket.api.response.alert.AlertType;
import org.springframework.stereotype.Component;

/**
 * 알림 메시지 생성. 문구는 정책(docs/policies/v1/domain/order.md "주문 알림", contents.md "뉴스 생성 알림")을
 * 따른다.
 */
@Component
class AlertMessageQuery {

    /** 거래일 갱신 알림 문구. */
    static final String TRADING_DAY_CHANGED_MESSAGE = "새 거래일이 시작됐어요.";

    /** 제보 기반 뉴스가 게시됐을 때의 알림 문구. */
    static final String REPORT_NEWS_PUBLISHED_MESSAGE = "제보를 바탕으로 뉴스가 게시되었어요.";

    /** 제보 내용이 부족해 뉴스가 생성되지 않았을 때의 알림 문구 (두 줄). */
    static final String REPORT_NEWS_SKIPPED_MESSAGE =
            "제보 내용이 부족해 뉴스를 생성하지 못했어요.\n내용을 보완한 뒤 다시 시도해 주세요.";

    /** 공시 기반 뉴스가 게시됐을 때의 알림 문구. */
    static final String DISCLOSURE_NEWS_PUBLISHED_MESSAGE = "공시를 바탕으로 뉴스가 게시되었어요.";

    /** 공시 내용이 부족해 뉴스가 생성되지 않았을 때의 알림 문구. */
    static final String DISCLOSURE_NEWS_SKIPPED_MESSAGE = "공시 내용이 부족해 뉴스를 생성하지 못했어요.";

    /** 뉴스 생성이 실패했을 때의 알림 문구 (공시·제보 공통). */
    static final String NEWS_FAILED_MESSAGE = "뉴스를 생성하지 못했어요. 다시 시도해 주세요.";

    /**
     * 뉴스 생성 결과 알림을 만든다. 이동 경로는 없다.
     *
     * @param event 뉴스 생성 결과 이벤트
     * @return 결과에 따라 {@link AlertType#NEWS_PUBLISHED}, {@link AlertType#NEWS_SKIPPED},
     *     {@link AlertType#NEWS_FAILED}. 뉴스 유형과 뉴스 ID를 담는다
     */
    public AlertResponse newsGenerationCompleted(NewsGenerationCompleted event) {
        boolean report = event.type() == NewsGenerationType.REPORT;
        AlertType alertType;
        String message;
        switch (event.outcome()) {
            case PUBLISHED -> {
                alertType = AlertType.NEWS_PUBLISHED;
                message = report ? REPORT_NEWS_PUBLISHED_MESSAGE
                        : DISCLOSURE_NEWS_PUBLISHED_MESSAGE;
            }
            case SKIPPED -> {
                alertType = AlertType.NEWS_SKIPPED;
                message = report ? REPORT_NEWS_SKIPPED_MESSAGE
                        : DISCLOSURE_NEWS_SKIPPED_MESSAGE;
            }
            default -> {
                alertType = AlertType.NEWS_FAILED;
                message = NEWS_FAILED_MESSAGE;
            }
        }
        return new AlertResponse(alertType, message, null, event.type().name(), event.newsId());
    }

    /**
     * 거래일 갱신 알림을 만든다. 이동 경로는 없다.
     *
     * @return {@link AlertType#TRADING_DAY_CHANGED} 알림
     */
    public AlertResponse tradingDayChanged() {
        return new AlertResponse(AlertType.TRADING_DAY_CHANGED, TRADING_DAY_CHANGED_MESSAGE, null,
                null, null);
    }
}
