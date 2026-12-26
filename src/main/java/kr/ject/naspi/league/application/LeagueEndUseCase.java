package kr.ject.naspi.league.application;

import java.time.LocalDateTime;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 종료 상태 전환 (LEA-12). 종료 시각이 지난 진행 중인 리그를 종료 상태({@code ENDED})로 바꾸고 초대 코드를
 * 폐기한다. 집계는 하지 않는다. 집계는 {@link LeagueEndAggregationUseCase}가 이 전환이 커밋된 뒤 별도 트랜잭션으로
 * 처리한다.
 *
 * <p>정책 (docs/policies/v1/domain/league.md "리그 시작 및 운영", "리그 결과"): 리그는 종료 시각에 종료되며 종료일
 * 변경과 조기 종료는 할 수 없다. 종료 상태부터 주문 접수·체결과 리그 내 화면 접근이 막히고 결과 페이지만 접근할 수
 * 있다. 종료 시각부터 전환까지 최대 1분 지연을 허용한다.
 *
 * <p>리그 행을 잠근 채 상태만 바꾸는 짧은 트랜잭션이다. 주문 접수·취소·체결과 거래일 전환도 같은 락을 쓰므로
 * 직렬화되고, 락을 기다리던 주문은 종료 상태를 보고 거절된다. 종료 상태로 바뀐 리그는 다시 전환하지 않으므로 서버
 * 재시작·중복 실행·여러 서버의 동시 실행에도 한 번만 처리된다.
 *
 * <p>종료 이벤트({@link LeagueEnded})는 여기서 발행하지 않는다. {@link LeagueEndScheduler}가 이 메서드의 커밋이
 * 끝난 뒤 트랜잭션 밖에서 발행한다.
 */
@Service
@RequiredArgsConstructor
public class LeagueEndUseCase {

    private final LeagueRepository leagueRepository;

    /**
     * 종료 시각이 지난 진행 중인 리그를 종료 상태로 전환한다.
     *
     * @param leagueId 리그 ID
     * @param now 실행 시각
     * @return 전환했으면 true. 리그가 없거나, 진행 중이 아니거나, 종료 시각 전이면 false
     */
    @Transactional
    public boolean end(long leagueId, LocalDateTime now) {
        // 주문 접수·취소·체결·거래일 전환과 같은 리그 락
        League league = leagueRepository.findWithLockById(leagueId).orElse(null);
        if (league == null || !league.isEndDue(now)) {
            return false;
        }
        league.end(now);
        return true;
    }
}
