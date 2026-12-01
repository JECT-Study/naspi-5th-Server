package kr.ject.naspi.websocket.application.topic.chart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Optional;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CandleChartTopicAuthorizerTest {

    private static final String CANDLES = "/topic/leagues/1/stocks/3/candles";
    private static final LoginMember MEMBER = new LoginMember(7L);

    private final LeagueQueryService leagueQueryService = mock(LeagueQueryService.class);
    private final StockQueryService stockQueryService = mock(StockQueryService.class);
    private final CandleChartTopicAuthorizer authorizer =
            new CandleChartTopicAuthorizer(leagueQueryService, stockQueryService);

    @Test
    @DisplayName("캔들 차트 구독 경로만 처리한다")
    void supportsOnlyCandleDestination() {
        assertThat(authorizer.supports(CANDLES)).isTrue();
        assertThat(authorizer.supports("/topic/leagues/1/stocks/3/orderbook")).isFalse();
        assertThat(authorizer.supports("/topic/leagues/1/stocks")).isFalse();
    }

    @Test
    @DisplayName("리그에 입장한 회원은 리그 종목의 캔들 차트를 구독할 수 있다")
    void playerCanSubscribe() {
        given(leagueQueryService.findAccessiblePlayerId(7L, 1L)).willReturn(Optional.of(30L));
        given(stockQueryService.findAllByLeagueId(1L)).willReturn(List.of(stock(3L)));

        assertThat(authorizer.canSubscribe(MEMBER, CANDLES)).isTrue();
    }

    @Test
    @DisplayName("리그에 입장하지 않았거나 종료 시각이 지났거나 없는 리그면 캔들 차트를 구독할 수 없다")
    void inaccessibleLeagueCannotSubscribe() {
        given(leagueQueryService.findAccessiblePlayerId(7L, 1L)).willReturn(Optional.empty());
        given(stockQueryService.findAllByLeagueId(1L)).willReturn(List.of(stock(3L)));

        assertThat(authorizer.canSubscribe(MEMBER, CANDLES)).isFalse();
    }

    @Test
    @DisplayName("리그에 없는 종목의 캔들 차트는 구독할 수 없다")
    void stockNotInLeagueCannotSubscribe() {
        given(leagueQueryService.findAccessiblePlayerId(7L, 1L)).willReturn(Optional.of(30L));
        given(stockQueryService.findAllByLeagueId(1L)).willReturn(List.of(stock(3L)));

        assertThat(authorizer.canSubscribe(MEMBER, "/topic/leagues/1/stocks/99/candles"))
                .isFalse();
    }

    @Test
    @DisplayName("경로 형식이 틀리면 구독할 수 없다")
    void malformedDestinationCannotSubscribe() {
        assertThat(authorizer.canSubscribe(MEMBER, "/topic/leagues/x/stocks/3/candles"))
                .isFalse();
    }

    private static LeagueStock stock(long stockId) {
        return new LeagueStock(stockId, "종목", "소개", null, 30L, 10_000L);
    }
}
