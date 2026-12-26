package kr.ject.naspi.admin.support;

import java.util.List;

/**
 * 어드민 목록의 한 페이지.
 *
 * @param items 행
 * @param number 0부터 시작하는 페이지 번호
 * @param hasNext 다음 페이지가 있는지
 * @param <T> 행 타입
 */
public record AdminPage<T>(List<T> items, int number, boolean hasNext) {

    /** 페이지당 행 수. */
    public static final int SIZE = 50;

    public boolean hasPrevious() {
        return number > 0;
    }
}
