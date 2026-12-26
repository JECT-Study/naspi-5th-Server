package kr.ject.naspi.admin.league;

/**
 * 리그 목록 정렬.
 */
public enum LeagueSort {

    CREATED_DESC("생성일 최신순", "l.created_at desc, l.id desc"),
    CREATED_ASC("생성일 오래된순", "l.created_at asc, l.id asc"),
    ENDS_ASC("종료 예정일 빠른순", "l.ends_at asc nulls last, l.id desc"),
    ID_DESC("ID 큰 순", "l.id desc"),
    ID_ASC("ID 작은 순", "l.id asc");

    private final String label;
    private final String orderBy;

    LeagueSort(String label, String orderBy) {
        this.label = label;
        this.orderBy = orderBy;
    }

    public String getLabel() {
        return label;
    }

    String orderBy() {
        return "order by " + orderBy;
    }
}
