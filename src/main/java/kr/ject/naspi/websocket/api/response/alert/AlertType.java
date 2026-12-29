package kr.ject.naspi.websocket.api.response.alert;

/** 알림 종류. */
public enum AlertType {

    /** 새 거래일이 시작됨. */
    TRADING_DAY_CHANGED,
    /** 내 공시·제보로 AI 뉴스가 게시됨. */
    NEWS_PUBLISHED,
    /** 내 공시·제보의 내용이 부족해 AI 뉴스가 생성되지 않음. */
    NEWS_SKIPPED,
    /** 내 공시·제보의 AI 뉴스 생성이 실패함. */
    NEWS_FAILED,
    /** 공시 게시. */
    DISCLOSURE,
    /** 뉴스 게시. */
    NEWS,
    /** 리그 진행 (시작, 종료 등). */
    LEAGUE
}
