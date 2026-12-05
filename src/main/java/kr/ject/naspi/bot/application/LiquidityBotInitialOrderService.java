package kr.ject.naspi.bot.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.bot.domain.BotQuoteRepository;
import kr.ject.naspi.bot.domain.LiquidityBotQuote;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.order.application.LimitOrderService;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.OrderQueryService;
import kr.ject.naspi.order.application.PlaceLimitOrder;
import kr.ject.naspi.order.domain.OrderSide;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 시작 시 유동성 봇 초기 주문 (BOT-01).
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "초기 주문 및 실행 일정"): 모든 사용자와 봇의 초기 자산 배분 후,
 * 사용자 거래 개시 전에 봇 명의로 모든 종목에 매수 지정가 50주와 매도 지정가 50주를 접수한다. 가격은 시초가
 * 10,000원 기준 매수 9,900원, 매도 10,100원이다. 일반 지정가 주문 경로를 그대로 써서 가격제한폭·호가 단위·
 * 자전거래 금지·자산 예약·정산이 사용자 주문과 같이 적용된다.
 *
 * <p>리그 시작 트랜잭션 안에서만 호출한다. 모든 초기 주문의 접수와 예약이 같은 트랜잭션에서 커밋되므로 사용자는
 * 모든 초기 주문이 접수된 시장 상태에서 거래를 시작한다.
 */
@Service
@RequiredArgsConstructor
public class LiquidityBotInitialOrderService {

    private final StockQueryService stockQueryService;
    private final LimitOrderService limitOrderService;
    private final OrderQueryService orderQueryService;
    private final BotQuoteRepository botQuoteRepository;
    private final Clock clock;

    /**
     * 모든 상장 종목에 봇의 초기 매수·매도 주문을 접수하고 호가 산정 기준 가격을 기록한다.
     *
     * <p>상장 순으로 종목마다 매수 다음 매도를 접수한다. 이미 접수된 (종목, 방향)의 열린 지정가 주문과 이미
     * 기록된 종목의 기준 가격은 건너뛰어 중복 수행하지 않는다.
     *
     * @param leagueId 리그 ID
     * @param botPlayerId 봇 플레이어 ID
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void placeInitialOrders(long leagueId, long botPlayerId) {
        LiquidityBotQuote quote = LiquidityBotQuote.opening();
        List<LeagueStock> stocks = stockQueryService.findAllByLeagueId(leagueId);

        Set<String> placed = new HashSet<>();
        for (OpenLimitOrder open : orderQueryService.findOpenLimitOrders(leagueId, botPlayerId)) {
            placed.add(key(open.stockId(), open.side()));
        }
        for (LeagueStock stock : stocks) {
            placeIfAbsent(placed, leagueId, botPlayerId, stock.stockId(), OrderSide.BUY,
                    quote.bidPrice());
            placeIfAbsent(placed, leagueId, botPlayerId, stock.stockId(), OrderSide.SELL,
                    quote.askPrice());
        }

        Set<Long> quoted = new HashSet<>();
        botQuoteRepository.findAllByLeagueId(leagueId)
                .forEach(existing -> quoted.add(existing.getStockId()));
        LocalDateTime now = LocalDateTime.now(clock);
        botQuoteRepository.saveAll(stocks.stream()
                .filter(stock -> !quoted.contains(stock.stockId()))
                .map(stock -> BotQuote.open(leagueId, stock.stockId(), botPlayerId,
                        quote.referencePrice(), now))
                .toList());
    }

    private void placeIfAbsent(Set<String> placed, long leagueId, long botPlayerId, long stockId,
            OrderSide side, long price) {
        if (placed.contains(key(stockId, side))) {
            return;
        }
        limitOrderService.placeLimitOrder(new PlaceLimitOrder(leagueId, botPlayerId, stockId, side,
                price, LiquidityBotQuote.TARGET_QUANTITY));
    }

    private String key(long stockId, OrderSide side) {
        return stockId + ":" + side;
    }
}
