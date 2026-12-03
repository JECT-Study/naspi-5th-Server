package kr.ject.naspi.websocket.api.response.chart;

/** 캔들 차트 봉 단위. 과거 캔들 조회 REST의 {@code interval} 값과 이름이 같다. */
public enum CandleInterval {

    /** 10분봉. KST 시계 기준 xx:00, xx:10 …. */
    MINUTE_10,
    /** 1시간봉. KST 시계 기준 xx:00. */
    HOUR_1,
    /** 1일봉. 거래일 1일 (1일차는 리그 시작 일시부터 다음 날 09:00 전까지). */
    DAY_1
}
