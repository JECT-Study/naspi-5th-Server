package kr.ject.naspi.league.domain;

/**
 * 플레이어 유형.
 */
public enum PlayerType {

    /** 회원이 직접 참여한 플레이어. */
    NORMAL,

    /** 유동성 봇. 리그당 1개이며 리그 시작 시 생성된다. 연결된 회원이 없고 대기실·참여 인원·상장·순위·결과 공개 대상이 아니다. */
    BOT
}
