package kr.ject.naspi.league.application;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueRepository;
import kr.ject.naspi.league.domain.LeagueStatus;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.PlayerRepository;
import kr.ject.naspi.league.domain.TradingDayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리그 단위 거래 직렬화. trade가 주문을 체결할 때 가장 먼저 호출한다. 회원 탈퇴는 거래 가능 판정 없이 잠그는
 * {@link #lockStartedLeaguesOfMember}를 호출한다.
 *
 * <p>리그 행에 비관적 쓰기 락을 걸어 같은 리그의 주문 처리를 한 번에 하나씩 진행한다. 여러 서버가
 * 떠 있어도 DB 락이므로 동작한다. 락은 호출한 트랜잭션이 끝날 때 풀리고, 호출한 쪽은 락을 잡은 뒤에
 * 현재가를 조회하고 정산해야 한다. 락 순서는 리그 락, asset 락(정산) 순이다 (docs/issues/v1/order.md ORD-03).
 * 체결은 락 → 거래일 확인({@link #requireTradingDayOpened}) 순으로 호출한다.
 */
@Service
@RequiredArgsConstructor
public class LeagueTradingService {

    private final LeagueRepository leagueRepository;
    private final TradingDayRepository tradingDayRepository;
    private final PlayerRepository playerRepository;
    private final Clock clock;

    /**
     * 리그에 거래 락을 걸고 거래 가능 여부를 판정한다. 주문을 처리하는 트랜잭션 안에서 호출해야 한다.
     * 시작 상태 리그는 초기 자산 배분이 끝난 것이므로(LeagueStartUseCase가 같은 트랜잭션으로
     * 처리) 별도로 보지 않는다.
     *
     * @param leagueId 리그 ID
     * @return 거래 가능하다고 판정한 시각. 호출한 쪽이 체결 시각으로 쓴다
     * @throws NaspiBizException 리그가 없거나 만료·삭제된 대기실인 경우({@link ErrorCode#LEAGUE_NOT_FOUND}),
     *     종료된 경우({@link ErrorCode#LEAGUE_ALREADY_ENDED}), 아직 시작하지 않은 경우
     *     ({@link ErrorCode#LEAGUE_NOT_TRADABLE})
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우 (락이 바로 풀려 직렬화가 되지 않는다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LocalDateTime lockForTrading(long leagueId) {
        League league = leagueRepository.findWithLockById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);
        league.requireTradable();
        return now;
    }

    /**
     * 거래 가능 판정 없이 리그에 락만 건다. 체결·거래일 전환·리그 종료와 같은 리그 락으로 직렬화하며, 종료된 리그도
     * 잠글 수 있다.
     *
     * @param leagueId 리그 ID
     * @return 락을 잡은 뒤의 시각
     * @throws NaspiBizException 리그가 없는 경우({@link ErrorCode#LEAGUE_NOT_FOUND})
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우 (락이 바로 풀려 직렬화가 되지 않는다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LocalDateTime lockForClosing(long leagueId) {
        leagueRepository.findWithLockById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        return LocalDateTime.now(clock);
    }

    /**
     * 회원이 참여 중인 진행 중 리그를 모두 잠근다. 회원 탈퇴가 그 리그들의 체결·거래일 전환·리그 종료와 겹치지 않게
     * 한다. 리그 ID 오름차순으로 잠가 서로 다른 회원의 탈퇴가 교착되지 않는다.
     *
     * @param memberId 탈퇴하는 회원 ID
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우 (락이 바로 풀려 직렬화가 되지 않는다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockStartedLeaguesOfMember(long memberId) {
        playerRepository.findAllByMemberIdAndLeagueStatus(memberId, LeagueStatus.STARTED).stream()
                .map(Player::getLeagueId)
                .sorted()
                .forEach(leagueRepository::findWithLockById);
    }

    /**
     * 진행 중인 리그에 락을 걸고 처리 시각을 돌려준다. 뉴스 발행과 주가 반영을 체결·거래일 전환·리그 종료와
     * 직렬화한다. 종료 시각이 지났어도 종료 상태로 전환되기 전이면 진행 중으로 본다
     * (docs/policies/v1/domain/league.md "리그 시작 및 운영").
     *
     * @param leagueId 리그 ID
     * @return 락을 잡은 뒤의 시각과 거래일. 진행 중이 아닌 리그(종료 포함)면 빈 값
     * @throws NaspiBizException 리그가 없는 경우({@link ErrorCode#LEAGUE_NOT_FOUND})
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이
     *     없는 경우 (락이 바로 풀려 직렬화가 되지 않는다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<LeagueMoment> lockIfStarted(long leagueId) {
        League league = leagueRepository.findWithLockById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        if (league.getStatus() != LeagueStatus.STARTED) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return Optional.of(new LeagueMoment(now, league.tradingSchedule().dayNumberAt(now)));
    }

    /**
     * 판정 시각의 거래일 번호를 정하고, 그 거래일로 전환이 끝났는지 확인한다. 09:00:00 이후 전환 처리 전에는
     * 새 거래일 시세(기준가)가 없고 직전 거래일 종가도 확정되지 않았으므로 예외를 던진다. 사용자 주문은
     * trade가 이 예외를 받아 전환을 먼저 끝내고 다시 처리한다.
     * {@link #lockForTrading} 뒤 같은 트랜잭션에서 호출해야 전환 커밋을 볼 수 있다.
     *
     * @param leagueId 리그 ID
     * @param at {@link #lockForTrading}이 돌려준 판정 시각
     * @return 1~7 사이의 거래일 번호
     * @throws NaspiBizException 거래일 전환 처리 전인 경우({@link ErrorCode#TRADING_DAY_CHANGE_PENDING})
     * @throws IllegalStateException 직전 거래일 행이 없는 경우 (리그 시작이 7일치를 저장하므로 불변식 위반)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int requireTradingDayOpened(long leagueId, LocalDateTime at) {
        League league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new NaspiBizException(ErrorCode.LEAGUE_NOT_FOUND));
        int dayNumber = league.tradingSchedule().dayNumberAt(at);
        if (dayNumber == 1) {
            return dayNumber;
        }
        boolean pending = tradingDayRepository.findByLeagueIdAndDayNumber(leagueId, dayNumber - 1)
                .orElseThrow(() -> new IllegalStateException("거래일이 없습니다: leagueId="
                        + leagueId + ", dayNumber=" + (dayNumber - 1)))
                .awaitsChangeAt(at);
        if (pending) {
            throw new NaspiBizException(ErrorCode.TRADING_DAY_CHANGE_PENDING);
        }
        return dayNumber;
    }
}
