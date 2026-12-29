package kr.ject.naspi.league.domain;

/**
 * 플레이어 유형.
 */
public enum PlayerType {

    /** 회원이 직접 참여한 플레이어. */
    NORMAL,

    /**
     * 매매봇. 연결된 회원이 없고 대기실·참여 인원·상장·순위·결과 공개 대상이 아니다. 지금은 새로 만들지 않으며, 유동성
     * 봇이 있던 이전 리그의 플레이어를 구분할 때 쓴다.
     */
    BOT
}
