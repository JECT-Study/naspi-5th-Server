package kr.ject.naspi.admin.support;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 검색 조건을 모아 네이티브 SQL의 WHERE 절과 파라미터를 만들고 실행한다. 값이 비어 있는 조건은 건너뛴다.
 */
public final class NativeSql {

    private final List<String> conditions = new ArrayList<>();
    private final Map<String, Object> params = new LinkedHashMap<>();

    /**
     * 값이 있으면 조건을 추가한다.
     *
     * @param condition 파라미터 {@code :name}을 쓰는 조건
     * @param name 파라미터 이름
     * @param value 값. null이거나 빈 문자열이면 조건을 추가하지 않는다
     * @return this
     */
    public NativeSql eq(String condition, String name, Object value) {
        if (value == null || value instanceof String text && text.isBlank()) {
            return this;
        }
        conditions.add(condition);
        params.put(name, value instanceof String text ? text.trim() : value);
        return this;
    }

    /**
     * 부분 일치 조건을 추가한다. 대소문자를 무시하도록 조건은 {@code lower(컬럼) like :name} 형태로 쓴다.
     *
     * @param condition 파라미터 {@code :name}을 쓰는 조건
     * @param name 파라미터 이름
     * @param text 찾을 문자열
     * @return this
     */
    public NativeSql contains(String condition, String name, String text) {
        if (text == null || text.isBlank()) {
            return this;
        }
        String escaped = text.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return eq(condition, name, "%" + escaped + "%");
    }

    /**
     * 값 목록 중 하나와 같은 조건을 추가한다.
     *
     * @param column 컬럼
     * @param name 파라미터 이름
     * @param values 값 목록. 비어 있으면 조건을 추가하지 않는다
     * @return this
     */
    public NativeSql in(String column, String name, Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return this;
        }
        conditions.add(column + " in (:" + name + ")");
        params.put(name, List.copyOf(values));
        return this;
    }

    /**
     * 일시 컬럼이 그 날짜 00:00 이후인 조건을 추가한다.
     *
     * @param column 일시 컬럼
     * @param name 파라미터 이름
     * @param date 시작 날짜 (포함)
     * @return this
     */
    public NativeSql dateFrom(String column, String name, LocalDate date) {
        return date == null ? this : eq(column + " >= :" + name, name, date.atStartOfDay());
    }

    /**
     * 일시 컬럼이 그 날짜가 끝나기 전인 조건을 추가한다.
     *
     * @param column 일시 컬럼
     * @param name 파라미터 이름
     * @param date 끝 날짜 (포함)
     * @return this
     */
    public NativeSql dateTo(String column, String name, LocalDate date) {
        return date == null ? this
                : eq(column + " < :" + name, name, date.plusDays(1).atStartOfDay());
    }

    /**
     * 조건을 모두 실행해 목록을 만든다.
     *
     * @param em 엔티티 매니저
     * @param select WHERE 절 앞까지의 SELECT 문
     * @param orderBy ORDER BY 절 (없으면 빈 문자열)
     * @param mapper 행 변환
     * @param <T> 행 타입
     * @return 전체 행
     */
    public <T> List<T> list(EntityManager em, String select, String orderBy,
                            Function<Tuple, T> mapper) {
        return query(em, select, orderBy).stream().map(mapper).toList();
    }

    /**
     * 조건을 실행해 한 페이지를 만든다. 다음 페이지 여부는 한 행을 더 읽어 판단한다.
     *
     * @param em 엔티티 매니저
     * @param select WHERE 절 앞까지의 SELECT 문
     * @param orderBy ORDER BY 절
     * @param page 0부터 시작하는 페이지 번호
     * @param mapper 행 변환
     * @param <T> 행 타입
     * @return 한 페이지
     */
    public <T> AdminPage<T> page(EntityManager em, String select, String orderBy, int page,
                                 Function<Tuple, T> mapper) {
        int number = Math.max(page, 0);
        Query query = createQuery(em, select, orderBy);
        query.setFirstResult(number * AdminPage.SIZE);
        query.setMaxResults(AdminPage.SIZE + 1);
        List<Tuple> rows = results(query);
        boolean hasNext = rows.size() > AdminPage.SIZE;
        return new AdminPage<>(rows.stream().limit(AdminPage.SIZE).map(mapper).toList(),
                number, hasNext);
    }

    private List<Tuple> query(EntityManager em, String select, String orderBy) {
        return results(createQuery(em, select, orderBy));
    }

    private Query createQuery(EntityManager em, String select, String orderBy) {
        String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        Query query = em.createNativeQuery(select + where + " " + orderBy, Tuple.class);
        params.forEach(query::setParameter);
        return query;
    }

    @SuppressWarnings("unchecked")
    private static List<Tuple> results(Query query) {
        return query.getResultList();
    }
}
