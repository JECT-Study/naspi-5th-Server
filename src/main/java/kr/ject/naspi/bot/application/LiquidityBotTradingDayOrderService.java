package kr.ject.naspi.bot.application;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.bot.domain.BotQuoteRepository;
import kr.ject.naspi.bot.domain.LiquidityBotQuote;
import kr.ject.naspi.bot.domain.LiquidityBotReferencePrice;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.market.application.DailyPriceLimit;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.OrderQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래일 전환 시 유동성 봇 주문 (BOT-05).
 *
 * <p>정책 (docs/policies/v1/domain/bot.md "초기 주문 및 실행 일정"): 거래일 전환 처리에서 이전 거래일 주문 만료와
 * 새 기준가·가격 범위 적용을 마친 뒤, 봇 명의로 모든 종목에 매수·매도 주문을 접수한다. 호가 산정 기준 가격은 해당 거래일
 * 기준가이고 가격·수량·유지와 교체는 정기 실행과 같다 ({@link LiquidityBotOrderService#supply}).
 *
 * <p>거래일 전환 트랜잭션(리그 락 보유) 안에서만 호출한다. 접수와 예약이 전환과 같이 커밋되므로 사용자는 봇 주문이
 * 접수된 시장에서 새 거래일을 시작하며, 접수에 실패하면 전환 전체가 롤백된다.
 */
@Service
@RequiredArgsConstructor
public class LiquidityBotTradingDayOrderService {

    private final LeagueTradingService leagueTradingService;
    private final StockQueryService stockQueryService;
    private final OrderQueryService orderQueryService;
    private final LiquidityBotOrderService liquidityBotOrderService;
    private final BotQuoteRepository botQuoteRepository;

    /**
     * 모든 종목에 봇의 매수·매도 주문을 해당 거래일 기준가로 접수하고 호가 산정 기준 가격을 기록한다.
     *
     * @param leagueId 리그 ID
     * @return 주문을 접수했으면 {@code true}, 봇이 없는 리그라 건너뛰었으면 {@code false}
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean placeTradingDayOrders(long leagueId) {
        List<BotQuote> botQuotes = botQuoteRepository.findAllByLeagueId(leagueId);
        if (botQuotes.isEmpty()) {
            return false;
        }

        LocalDateTime at = leagueTradingService.lockForTrading(leagueId);
        int tradingDay = leagueTradingService.requireTradingDayOpened(leagueId, at);
        int listedStockCount = stockQueryService.findAllByLeagueId(leagueId).size();
        long botPlayerId = botQuotes.getFirst().getBotPlayerId();
        Map<Long, List<OpenLimitOrder>> openOrders = orderQueryService
                .findOpenLimitOrders(leagueId, botPlayerId).stream()
                .collect(Collectors.groupingBy(OpenLimitOrder::stockId));

        for (BotQuote botQuote : botQuotes) {
            long stockId = botQuote.getStockId();
            DailyPriceLimit limit = stockQueryService.getDailyPriceLimit(leagueId, stockId,
                    tradingDay);
            LiquidityBotQuote quote = LiquidityBotQuote
                    .around(LiquidityBotReferencePrice.ofBasePrice(limit.basePrice()))
                    .within(limit.lowerLimitPrice(), limit.upperLimitPrice());
            botQuote.refresh(quote.referencePrice(), at);
            liquidityBotOrderService.supply(leagueId, botPlayerId, stockId, quote,
                    listedStockCount, openOrders.getOrDefault(stockId, List.of()));
        }
        return true;
    }
}
