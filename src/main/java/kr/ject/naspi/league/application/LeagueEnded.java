package kr.ject.naspi.league.application;

import java.time.LocalDateTime;

/**
 * 리그 종료 이벤트. 리그가 종료 상태로 전환되었음을 알린다. websocket 알림 발행(WS-04)에 쓴다. 하위 모듈의 후속
 * 처리는 이 이벤트가 아니라 리그 종료 UseCase가 직접 호출한다.
 *
 * <p>{@link LeagueEndScheduler}가 종료 상태 전환({@link LeagueEndUseCase#end})이 커밋된 뒤 트랜잭션 밖에서 한 번
 * 발행한다. 발행 시점에는 리그가 종료 상태이지만 결과 집계({@link LeagueEndAggregationUseCase})는 시작 전이거나
 * 진행 중이므로, 구독하는 쪽은 결과를 조회하지 말고 이벤트 값만 쓴다. 트랜잭션이 없으므로
 * {@code @TransactionalEventListener}가 아니라 {@code @EventListener}로 받고, 발행 스레드(스케줄러)를 막지 않도록
 * 비동기로 처리한다. 전환은 리그당 한 번뿐이라 같은 리그에 여러 번 오지 않는다.
 *
 * @param leagueId 리그 ID
 * @param endedAt 리그 종료 시각 (리그의 종료 일시)
 */
public record LeagueEnded(long leagueId, LocalDateTime endedAt) {
}
