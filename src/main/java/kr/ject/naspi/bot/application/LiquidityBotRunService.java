package kr.ject.naspi.bot.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import kr.ject.naspi.bot.domain.BotQuote;
import kr.ject.naspi.bot.domain.BotQuoteRepository;
import kr.ject.naspi.bot.domain.LiquidityBotQuote;
import kr.ject.naspi.bot.domain.LiquidityBotReferencePrice;
import kr.ject.naspi.bot.domain.LiquidityBotSchedule;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.league.application.LeagueTradingDay;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.league.application.TradingDayPeriod;
import kr.ject.naspi.market.application.DailyPriceLimit;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.order.application.OpenLimitOrder;
import kr.ject.naspi.order.application.OrderQueryService;
import kr.ject.naspi.order.application.TradeDailyTotal;
import kr.ject.naspi.order.application.TradeQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 유동성 봇 30분 주기 정기 실행 (BOT-02). 회차가 된 리그의 종목마다 호가 산정 기준 가격과 매수·매도 가격을
 * 정하고 {@code bot_quote}를 갱신한다. 회차는 거래일 시작 시각(1일차는 리그 시작 시각) + 30분 × k다.
 *
 * <p>방향마다 기존 주문의 가격·잔량이 새 호가·목표 수량과 같으면 유지하고, 다르면 취소 후 교체한다 (BOT-04).
 * 한 회차는 한 트랜잭션이며 취소·접수 결과가 불명확한 예외는 전파해 회차 전체를 롤백하고 다음 폴링이 주문 이력을
 * 다시 읽어 재시도한다. 같은 봇·종목의 중복 처리는 리그 락, 락 뒤 회차 재판정, 최대 1건 판정으로 막는다.
 * 체결이 일어나도 즉시 반응하지 않고 다음 정기 실행에서 최근 15분 체결로 반영한다.
 */
@Service
@RequiredArgsConstructor
public class LiquidityBotRunService {

    private final LeagueQueryService leagueQueryService;
    private final LeagueTradingService leagueTradingService;
    private final StockQueryService stockQueryService;
    private final TradeQueryService tradeQueryService;
    private final OrderQueryService orderQueryService;
    private final LiquidityBotOrderService liquidityBotOrderService;
    private final BotQuoteRepository botQuoteRepository;
    private final Clock clock;

    /**
     * 리그의 정기 실행 회차가 되었고 아직 실행하지 않았다면 실행한다.
     *
     * @param leagueId 리그 ID
     * @return 실행했으면 {@code true}
     * @throws kr.ject.naspi.global.exception.NaspiBizException 거래일 전환 처리 전이거나 리그가 종료된 경우
     */
    @Transactional
    public boolean runIfDue(long leagueId) {
        Optional<LeagueTradingDay> day = leagueQueryService.findCurrentTradingDay(leagueId);
        if (day.isEmpty() || !isDue(leagueId, day.get().dayNumber(), LocalDateTime.now(clock))) {
            return false;
        }

        LocalDateTime at = leagueTradingService.lockForTrading(leagueId);
        int tradingDay = leagueTradingService.requireTradingDayOpened(leagueId, at);
        if (!isDue(leagueId, tradingDay, at)) {
            return false;
        }

        List<BotQuote> botQuotes = botQuoteRepository.findAllByLeagueId(leagueId);
        int listedStockCount = stockQueryService.findAllByLeagueId(leagueId).size();
        // 락 뒤 한 번만 조회한다. 종목 X의 봇 주문은 X 처리 중에만 취소·접수되고, 다른 종목에서 생긴 봇 주문은
        // X의 봇 주문과 체결되지 않으며, 리그 락으로 사용자 주문·체결이 끼어들지 못한다.
        long botPlayerId = botQuotes.getFirst().getBotPlayerId();
        Map<Long, List<OpenLimitOrder>> openOrders = orderQueryService
                .findOpenLimitOrders(leagueId, botPlayerId).stream()
                .collect(Collectors.groupingBy(OpenLimitOrder::stockId));

        for (BotQuote botQuote : botQuotes) {
            long stockId = botQuote.getStockId();
            DailyPriceLimit limit = stockQueryService.getDailyPriceLimit(leagueId, stockId,
                    tradingDay);
            TradeDailyTotal recent = tradeQueryService.getTotalBetween(stockId, tradingDay,
                    at.minus(LiquidityBotReferencePrice.RECENT_WINDOW), at);
            long reference = LiquidityBotReferencePrice.select(recent.quantity(),
                    recent.amount(), botQuote.getReferencePrice());
            LiquidityBotQuote quote = LiquidityBotQuote.around(reference)
                    .within(limit.lowerLimitPrice(), limit.upperLimitPrice());
            botQuote.refresh(quote.referencePrice(), at);
            liquidityBotOrderService.supply(leagueId, botPlayerId, stockId, quote,
                    listedStockCount, openOrders.getOrDefault(stockId, List.of()));
        }
        return true;
    }

    /**
     * 일정 기준 시각은 그 거래일의 시작 시각이다. 1일차는 리그 시작(거래 개시) 시각이고, 2일차 이후는 거래일 전환
     * 시각(09:00)이므로 09:30부터 30분 간격이며 09:00 정각은 정기 실행 대상이 아니다. 가장 최근 회차가 있고 그
     * 회차 이후 실행한 적이 없으면 실행 대상이다.
     */
    private boolean isDue(long leagueId, int tradingDay, LocalDateTime now) {
        LocalDateTime anchor = leagueQueryService.findTradingDayPeriods(leagueId).stream()
                .filter(period -> period.dayNumber() == tradingDay)
                .map(TradingDayPeriod::startsAt)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "거래일 구간이 없습니다: leagueId=" + leagueId + ", day=" + tradingDay));
        Optional<LocalDateTime> slot = new LiquidityBotSchedule(anchor).latestRunAt(now);
        if (slot.isEmpty()) {
            return false;
        }
        return botQuoteRepository.findLastRunAt(leagueId)
                .map(lastRunAt -> lastRunAt.isBefore(slot.get()))
                .orElse(false);
    }
}
