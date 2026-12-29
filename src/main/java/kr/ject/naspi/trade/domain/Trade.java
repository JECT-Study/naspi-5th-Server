package kr.ject.naspi.trade.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.util.Objects;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 체결 기록 (ERD: trade). 주문은 상대 주문 없이 전량 즉시 체결되므로 주문 1건이 체결 1건이고, 한 행은 주문자 한 명의
 * 매수 또는 매도다 (docs/policies/v1/domain/order.md "체결").
 *
 * <p>정산과 같은 트랜잭션에서 저장하며 저장한 뒤에는 바꾸지 않는다. 플레이어와 요청 ID의 유니크 제약으로 같은 요청이 두 번
 * 체결되지 않는다.
 */
@Entity
@Table(name = "trade",
        uniqueConstraints = @UniqueConstraint(name = "uk_trade_player_request",
                columnNames = {"player_id", "request_id"}),
        indexes = {
            @Index(name = "idx_trade_player_executed",
                    columnList = "player_id, executed_at, id"),
            @Index(name = "idx_trade_stock_executed",
                    columnList = "stock_id, executed_at, id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Trade {

    /** 요청 ID 최대 길이. */
    public static final int MAX_REQUEST_ID_LENGTH = 64;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false, updatable = false)
    private Long leagueId;

    @Column(name = "player_id", nullable = false, updatable = false)
    private Long playerId;

    @Column(name = "stock_id", nullable = false, updatable = false)
    private Long stockId;

    /** 체결된 거래일 번호 (1~7). */
    @Column(name = "trading_day", nullable = false, updatable = false)
    private int tradingDay;

    @Enumerated(EnumType.STRING)
    @Column(name = "side", nullable = false, updatable = false, length = 4)
    private TradeSide side;

    /** 체결가 (1주당 원). 주문을 처리한 시점의 현재가다. */
    @Column(name = "price", nullable = false, updatable = false)
    private long price;

    /** 체결 수량 (주). */
    @Column(name = "quantity", nullable = false, updatable = false)
    private long quantity;

    /** 체결 금액 (원). {@code 체결가 × 체결 수량}. */
    @Column(name = "amount", nullable = false, updatable = false)
    private long amount;

    /** 중복 요청 방지용 ID. 요청 ID가 생기기 전의 체결은 {@code null}이다. */
    @Column(name = "request_id", updatable = false, length = MAX_REQUEST_ID_LENGTH)
    private String requestId;

    @Column(name = "executed_at", nullable = false, updatable = false)
    private LocalDateTime executedAt;

    private Trade(TradeOrder order, int tradingDay, long price, LocalDateTime executedAt) {
        this.leagueId = order.leagueId();
        this.playerId = order.playerId();
        this.stockId = order.stockId();
        this.tradingDay = tradingDay;
        this.side = order.side();
        this.price = price;
        this.quantity = order.quantity();
        this.amount = Math.multiplyExact(price, order.quantity());
        this.requestId = order.requestId();
        this.executedAt = Objects.requireNonNull(executedAt, "executedAt");
    }

    /**
     * 주문을 전량 체결한 기록을 만든다.
     *
     * @param order 주문
     * @param tradingDay 체결된 거래일 번호
     * @param price 체결가 (1주당 원)
     * @param executedAt 체결 일시
     * @return 체결 기록 (저장 전)
     */
    public static Trade execute(TradeOrder order, int tradingDay, long price,
            LocalDateTime executedAt) {
        validateQuantity(order.quantity());
        return new Trade(order, tradingDay, price, executedAt);
    }

    /**
     * 주문 수량이 1주 단위의 양의 정수인지 확인한다.
     *
     * @param quantity 주문 수량 (주)
     * @throws NaspiBizException 1주 미만인 경우 ({@link ErrorCode#INVALID_ORDER_QUANTITY})
     */
    public static void validateQuantity(long quantity) {
        if (quantity < 1) {
            throw new NaspiBizException(ErrorCode.INVALID_ORDER_QUANTITY);
        }
    }
}
