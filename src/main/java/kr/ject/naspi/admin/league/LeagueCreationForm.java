package kr.ject.naspi.admin.league;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.MultiValueMap;

/**
 * 리그 생성 화면의 입력. 종목 입력란은 이름에 회원 ID를 붙여({@code stockName_12}) 회원별로 구분한다.
 *
 * @param leagueName 리그 이름
 * @param hostId 방장 회원 ID. 고르지 않았으면 null
 * @param start 만든 뒤 바로 시작할지 여부
 * @param stocks 선택한 회원 ID별 종목 (선택한 순서)
 */
public record LeagueCreationForm(String leagueName, Long hostId, boolean start,
                                 Map<Long, StockInput> stocks) {

    static LeagueCreationForm empty() {
        return new LeagueCreationForm("", null, true, Map.of());
    }

    static LeagueCreationForm from(MultiValueMap<String, String> params) {
        Map<Long, StockInput> stocks = new LinkedHashMap<>();
        for (String id : params.getOrDefault("memberIds", List.of())) {
            stocks.put(Long.valueOf(id), new StockInput(
                    params.getFirst("stockName_" + id), params.getFirst("stockDescription_" + id)));
        }
        String hostId = params.getFirst("hostId");
        return new LeagueCreationForm(params.getFirst("leagueName"),
                hostId == null ? null : Long.valueOf(hostId), params.containsKey("start"), stocks);
    }

    public boolean selected(Long memberId) {
        return stocks.containsKey(memberId);
    }

    /**
     * 화면에 채울 종목 이름을 구한다.
     *
     * @param member 회원
     * @return 입력한 종목 이름. 선택하지 않은 회원이면 회원 이름
     */
    public String stockName(MemberOption member) {
        StockInput stock = stocks.get(member.id());
        return stock == null ? member.name() : stock.name();
    }

    /**
     * 화면에 채울 종목 소개를 구한다.
     *
     * @param member 회원
     * @return 입력한 종목 소개. 선택하지 않은 회원이면 기본 소개
     */
    public String stockDescription(MemberOption member) {
        StockInput stock = stocks.get(member.id());
        return stock == null ? member.name() + "의 종목" : stock.description();
    }

    /**
     * 회원이 상장할 종목.
     *
     * @param name 종목 이름
     * @param description 종목 소개
     */
    public record StockInput(String name, String description) {
    }
}
