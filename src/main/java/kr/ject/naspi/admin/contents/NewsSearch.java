package kr.ject.naspi.admin.contents;

import java.time.LocalDate;
import java.util.List;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsStatus;
import kr.ject.naspi.contents.domain.NewsType;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/**
 * 뉴스 목록 검색 조건. 비어 있는 조건은 적용하지 않는다.
 *
 * @param keyword 제목·본문 (부분 일치)
 * @param newsId 뉴스 ID
 * @param leagueId 리그 ID
 * @param leagueName 리그 이름 (부분 일치)
 * @param stockName 종목 이름 (부분 일치)
 * @param disclosureId 원본 공시 ID
 * @param type 유형 (공시 기반, 제보)
 * @param sentiment 호재·악재
 * @param statuses 상태 (여러 개 중 하나)
 * @param tradingDay 거래일 (일차)
 * @param createdFrom 생성일 시작
 * @param createdTo 생성일 끝
 */
public record NewsSearch(
        String keyword,
        Long newsId,
        Long leagueId,
        String leagueName,
        String stockName,
        Long disclosureId,
        NewsType type,
        NewsSentiment sentiment,
        List<NewsStatus> statuses,
        Integer tradingDay,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = ISO.DATE) LocalDate createdTo) {

    public boolean hasStatus(NewsStatus status) {
        return statuses != null && statuses.contains(status);
    }

    List<String> statusNames() {
        return statuses == null ? List.of() : statuses.stream().map(Enum::name).toList();
    }

    String typeName() {
        return type == null ? null : type.name();
    }

    String sentimentName() {
        return sentiment == null ? null : sentiment.name();
    }
}
