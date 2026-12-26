package kr.ject.naspi.admin.support;

import jakarta.persistence.Tuple;
import java.sql.Clob;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 네이티브 쿼리 결과({@link Tuple})의 값을 화면용 타입으로 꺼낸다. DB마다 다른 JDBC 타입(숫자, 일시, CLOB)을 맞춘다.
 */
public final class Rows {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Rows() {
    }

    /**
     * 정수 값을 꺼낸다.
     *
     * @param row 행
     * @param alias 열 별칭
     * @return 값. 없으면 null
     */
    public static Long longValue(Tuple row, String alias) {
        return row.get(alias) instanceof Number number ? number.longValue() : null;
    }

    /**
     * 참·거짓 값을 꺼낸다.
     *
     * @param row 행
     * @param alias 열 별칭
     * @return 값. 없으면 false
     */
    public static boolean bool(Tuple row, String alias) {
        Object value = row.get(alias);
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value instanceof Number number && number.intValue() != 0;
    }

    /**
     * 문자열 값을 꺼낸다. CLOB도 문자열로 읽는다.
     *
     * @param row 행
     * @param alias 열 별칭
     * @return 값. 없으면 null
     */
    public static String text(Tuple row, String alias) {
        Object value = row.get(alias);
        if (value instanceof Clob clob) {
            try {
                return clob.getSubString(1, (int) clob.length());
            } catch (SQLException e) {
                throw new IllegalStateException("CLOB 값을 읽지 못했습니다: " + alias, e);
            }
        }
        return value == null ? null : value.toString();
    }

    /**
     * 일시 값을 {@code yyyy-MM-dd HH:mm:ss} 문자열로 꺼낸다.
     *
     * @param row 행
     * @param alias 열 별칭
     * @return 값. 없으면 null
     */
    public static String dateTime(Tuple row, String alias) {
        Object value = row.get(alias);
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime().format(DATE_TIME);
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.format(DATE_TIME);
        }
        return value == null ? null : value.toString();
    }
}
