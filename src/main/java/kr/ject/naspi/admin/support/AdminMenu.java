package kr.ject.naspi.admin.support;

import java.util.List;
import kr.ject.naspi.admin.AdminProfiles;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 어드민 메뉴 구조. 대분류는 GNB(상단), 소메뉴는 LNB(좌측)에 그린다. 템플릿에서 {@code ${@adminMenu}}로 쓴다.
 */
@Component("adminMenu")
@Profile(AdminProfiles.ENABLED)
public class AdminMenu {

    private static final List<Category> CATEGORIES = List.of(
            new Category("대시보드", List.of(
                    new Item("dashboard", "현황", "/admin/"))),
            new Category("운영", List.of(
                    new Item("leagues", "리그", "/admin/leagues"),
                    new Item("members", "회원", "/admin/members"))),
            new Category("콘텐츠", List.of(
                    new Item("news", "뉴스", "/admin/news"),
                    new Item("disclosures", "공시", "/admin/disclosures"))),
            new Category("도구", List.of(
                    new Item("playground", "뉴스 생성 테스트", "/admin/news-playground"))));

    public List<Category> categories() {
        return CATEGORIES;
    }

    /**
     * 메뉴가 속한 대분류를 찾는다.
     *
     * @param key 메뉴 키
     * @return 대분류. 없으면 첫 번째 대분류
     */
    public Category categoryOf(String key) {
        return CATEGORIES.stream().filter(category -> category.contains(key))
                .findFirst().orElse(CATEGORIES.getFirst());
    }

    /**
     * 메뉴를 찾는다.
     *
     * @param key 메뉴 키
     * @return 메뉴. 없으면 null
     */
    public Item item(String key) {
        return CATEGORIES.stream().flatMap(category -> category.items().stream())
                .filter(item -> item.key().equals(key)).findFirst().orElse(null);
    }

    /**
     * 대분류 (GNB).
     *
     * @param label 이름
     * @param items 소메뉴 (LNB)
     */
    public record Category(String label, List<Item> items) {

        public boolean contains(String key) {
            return items.stream().anyMatch(item -> item.key().equals(key));
        }

        public String url() {
            return items.getFirst().url();
        }
    }

    /**
     * 소메뉴 (LNB).
     *
     * @param key 화면 키
     * @param label 이름
     * @param url 경로
     */
    public record Item(String key, String label, String url) {
    }
}
