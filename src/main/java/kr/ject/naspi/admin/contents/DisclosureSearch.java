package kr.ject.naspi.admin.contents;

import java.time.LocalDate;
import kr.ject.naspi.contents.domain.DisclosureStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/**
 * 공시 목록 검색 조건. 비어 있는 조건은 적용하지 않는다.
 *
 * @param keyword 제목·본문·AI 요약 (부분 일치)
 * @param disclosureId 공시 ID
 * @param leagueId 리그 ID
 * @param leagueName 리그 이름 (부분 일치)
 * @param stockName 종목 이름 (부분 일치)
 * @param authorName 작성자(상장자) 이름 (부분 일치)
 * @param status 상태
 * @param tradingDay 거래일 (일차)
 * @param createdFrom 작성일 시작
 * @param createdTo 작성일 끝
 */
public record DisclosureSearch(
        String keyword,
        Long disclosureId,
        Long leagueId,
        String leagueName,
        String stockName,
        String authorName,
        DisclosureStatus status,
        Integer tradingDay,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdTo) {

    String statusName() {
        return status == null ? null : status.name();
    }
}
