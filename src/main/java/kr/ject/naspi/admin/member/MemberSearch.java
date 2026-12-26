package kr.ject.naspi.admin.member;

import java.time.LocalDate;
import kr.ject.naspi.league.domain.LeagueStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/**
 * 회원 목록 검색 조건. 비어 있는 조건은 적용하지 않는다.
 *
 * @param memberId 회원 ID
 * @param name 이름 (부분 일치)
 * @param joinedFrom 가입일 시작
 * @param joinedTo 가입일 끝
 * @param leagueId 참여(대기 포함)한 리그 ID
 * @param leagueStatus 이 상태의 리그에 참여(대기 포함) 중인 회원
 */
public record MemberSearch(
        Long memberId,
        String name,
        @DateTimeFormat(iso = ISO.DATE) LocalDate joinedFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate joinedTo,
        Long leagueId,
        LeagueStatus leagueStatus) {

    String leagueStatusName() {
        return leagueStatus == null ? null : leagueStatus.name();
    }
}
