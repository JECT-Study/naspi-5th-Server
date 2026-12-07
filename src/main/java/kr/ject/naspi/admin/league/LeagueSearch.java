package kr.ject.naspi.admin.league;

import java.time.LocalDate;
import java.util.List;
import kr.ject.naspi.league.domain.LeagueStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/**
 * 리그 목록 검색 조건. 비어 있는 조건은 적용하지 않는다.
 *
 * @param leagueId 리그 ID
 * @param name 리그 이름 (부분 일치)
 * @param inviteCode 초대 코드 (부분 일치)
 * @param statuses 상태 (여러 개 중 하나)
 * @param memberName 참여자(대기자 포함) 이름 (부분 일치)
 * @param createdFrom 생성일 시작
 * @param createdTo 생성일 끝
 * @param startedFrom 시작일 시작
 * @param startedTo 시작일 끝
 * @param endsFrom 종료 예정일 시작
 * @param endsTo 종료 예정일 끝
 * @param sort 정렬 ({@link LeagueSort} 이름). 없으면 생성일 최신순
 */
public record LeagueSearch(
        Long leagueId,
        String name,
        String inviteCode,
        List<LeagueStatus> statuses,
        String memberName,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdTo,
        @DateTimeFormat(iso = ISO.DATE) LocalDate startedFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate startedTo,
        @DateTimeFormat(iso = ISO.DATE) LocalDate endsFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate endsTo,
        LeagueSort sort) {

    public boolean hasStatus(LeagueStatus status) {
        return statuses != null && statuses.contains(status);
    }

    List<String> statusNames() {
        return statuses == null ? List.of() : statuses.stream().map(Enum::name).toList();
    }

    LeagueSort sortOrDefault() {
        return sort == null ? LeagueSort.CREATED_DESC : sort;
    }
}
