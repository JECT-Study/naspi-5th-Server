package kr.ject.naspi.trade.domain;

import java.util.List;
import java.util.Optional;

/**
 * 체결 기록 저장소. 체결 기록은 추가만 하고 수정·삭제하지 않으므로 저장과 조회만 선언한다.
 */
public interface TradeRepository {

    /**
     * 체결 기록을 저장한다.
     *
     * @param trade 체결 기록
     * @return 저장된 체결 기록 (ID 발급됨)
     */
    Trade save(Trade trade);

    /**
     * 플레이어가 같은 요청 ID로 이미 체결한 기록을 조회한다.
     *
     * @param playerId 플레이어 ID
     * @param requestId 요청 ID
     * @return 체결 기록 (없으면 빈 값)
     */
    Optional<Trade> findByPlayerIdAndRequestId(long playerId, String requestId);

    /**
     * 플레이어의 체결 기록을 최신순으로 조회한다.
     *
     * @param playerId 플레이어 ID
     * @return 체결 일시·ID 내림차순 체결 기록
     */
    List<Trade> findAllByPlayerIdOrderByExecutedAtDescIdDesc(long playerId);

    /**
     * 플레이어의 종목 하나의 체결 기록을 최신순으로 조회한다.
     *
     * @param playerId 플레이어 ID
     * @param stockId 종목 ID
     * @return 체결 일시·ID 내림차순 체결 기록
     */
    List<Trade> findAllByPlayerIdAndStockIdOrderByExecutedAtDescIdDesc(long playerId,
            long stockId);

    /**
     * 종목의 체결 수량 전체를 체결 순서로 조회한다. 캔들 거래량 집계에 쓴다.
     *
     * @param stockId 종목 ID
     * @return 체결 일시·ID 오름차순 체결 수량
     */
    List<VolumePoint> findVolumesByStockId(long stockId);
}
