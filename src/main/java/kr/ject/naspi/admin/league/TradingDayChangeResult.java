package kr.ject.naspi.admin.league;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 거래일 강제 전환 결과. 세션을 쓰지 않으므로 이름을 쿼리 파라미터로 넘겨 상세 화면에 문구를 보여준다.
 */
@Getter
@RequiredArgsConstructor
public enum TradingDayChangeResult {

    CHANGED(true, "다음 거래일로 전환했습니다."),
    ENDING(true, "마지막 거래일을 끝냈습니다. 리그 종료와 결과 집계는 1분 안에 처리됩니다."),
    NOT_STARTED(false, "진행 중인 리그가 아니라 전환하지 않았습니다."),
    DAY_MISMATCH(false, "화면을 연 뒤 거래일이 이미 바뀌어 전환하지 않았습니다. 현재 거래일을 확인해 주세요."),
    ALREADY_ENDING(false, "이미 종료 시각이 지나 리그 종료 처리를 기다리고 있습니다.");

    private final boolean success;
    private final String message;
}
