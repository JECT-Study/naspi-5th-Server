package kr.ject.naspi.websocket.application.topic.chart;

import java.util.regex.Matcher;
import kr.ject.naspi.common.security.LoginMember;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.websocket.application.TopicSubscriptionAuthorizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 캔들 차트 토픽 구독 권한. 과거 캔들 조회 REST와 같은 조건으로, 리그에 입장한 회원이 종료 시각 전 리그의 종목
 * 경로를 구독할 때만 허용한다.
 *
 * <p>리그에 입장하지 않은 회원, 종료 시각이 지났거나 없는 리그, 리그에 없는 종목은 거절한다. 시작 전 리그(대기실)는
 * REST처럼 허용하며, 봉이 없으므로 리그가 시작될 때까지 메시지가 없다.
 */
@Component
@RequiredArgsConstructor
public class CandleChartTopicAuthorizer implements TopicSubscriptionAuthorizer {

    private final LeagueQueryService leagueQueryService;
    private final StockQueryService stockQueryService;

    @Override
    public boolean supports(String destination) {
        return CandleChartTopic.DESTINATION.matcher(destination).matches();
    }

    @Override
    public boolean canSubscribe(LoginMember member, String destination) {
        Matcher matcher = CandleChartTopic.DESTINATION.matcher(destination);
        if (!matcher.matches()) {
            return false;
        }
        long leagueId = Long.parseLong(matcher.group(1));
        long stockId = Long.parseLong(matcher.group(2));
        if (leagueQueryService.findAccessiblePlayerId(member.memberId(), leagueId).isEmpty()) {
            return false;
        }
        return stockQueryService.findAllByLeagueId(leagueId).stream()
                .anyMatch(stock -> stock.stockId() == stockId);
    }
}
