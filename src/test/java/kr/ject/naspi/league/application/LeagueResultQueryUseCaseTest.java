package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import kr.ject.naspi.league.application.LeagueResultView.DailyAsset;
import kr.ject.naspi.league.application.LeagueResultView.ListedStock;
import kr.ject.naspi.league.application.LeagueResultView.ResultHolding;
import kr.ject.naspi.league.application.LeagueResultView.ResultPlayer;
import kr.ject.naspi.league.application.LeagueResultView.ResultStock;
import kr.ject.naspi.league.domain.DailyAssetSnapshot;
import kr.ject.naspi.league.domain.FinalAsset;
import kr.ject.naspi.league.domain.FinalHolding;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.LeagueResult;
import kr.ject.naspi.league.domain.LeagueResultHolding;
import kr.ject.naspi.league.domain.LeagueResultPlayer;
import kr.ject.naspi.league.domain.LeagueResultStock;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.Ranked;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 리그 결과 조회(LEA-14·LEA-15). 결과 스냅샷 행을 직접 저장하고 조회 결과를 확인한다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({LeagueResultQueryUseCase.class, StockQueryService.class, LocalStockSnapshotCache.class,
        MutableClock.Config.class})
class LeagueResultQueryUseCaseTest {

    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 16, 10, 0);
    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 16, 15, 0);
    private static final LocalDateTime ENDS_AT = LocalDateTime.of(2026, 11, 23, 9, 0);

    @Autowired
    private LeagueResultQueryUseCase useCase;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private MutableClock clock;

    private long memberSeq = 0;
    private int inviteSeq = 0;

    @BeforeEach
    void setClock() {
        clock.setTo(ENDS_AT.plusMinutes(5));
    }

    @Test
    @DisplayName("최종 순위와 참여자별 현금, 종목별 보유 수량·평가액, 총자산, 손익, 수익률을 공개한다")
    void finalRankingAndDetails() {
        League league = league();
        Player first = player(league, STARTED_AT.minusHours(3));
        Player second = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        long stockA = stock(league, first, "에이전자");
        long stockB = stock(league, second, "비상사");
        final long stockC = stock(league, third, "씨바이오");
        startAndEnd(league, first, second, third);
        LeagueResult result = result(league);
        resultStock(result, stockA, 10_400);
        resultStock(result, stockB, 9_000);
        resultStock(result, stockC, 10_000);
        final LeagueResultPlayer firstRow = resultRow(result, first, 1, 40_000_000,
                holding(stockA, 2_500, 26_000_000), holding(stockB, 1_250, 11_250_000));
        resultRow(result, second, 2, 70_000_000);
        resultRow(result, third, 3, 60_000_000);
        entityManager.flush();
        entityManager.clear();

        LeagueResultView view = useCase.getResult(first.getMemberId(), league.getId());

        assertThat(view.leagueId()).isEqualTo(league.getId());
        assertThat(view.name()).isEqualTo("결과 리그");
        assertThat(view.startedAt()).isEqualTo(STARTED_AT);
        assertThat(view.endsAt()).isEqualTo(ENDS_AT);
        assertThat(view.stocks()).containsExactly(
                new ResultStock(stockA, "에이전자", 10_400),
                new ResultStock(stockB, "비상사", 9_000),
                new ResultStock(stockC, "씨바이오", 10_000));
        assertThat(view.players()).extracting(ResultPlayer::playerId, ResultPlayer::rank,
                        ResultPlayer::me)
                .containsExactly(tuple(first.getId(), 1, true), tuple(second.getId(), 2, false),
                        tuple(third.getId(), 3, false));
        ResultPlayer top = view.players().get(0);
        assertThat(top.name()).isEqualTo(firstRow.getDisplayName());
        assertThat(top.cash()).isEqualTo(40_000_000L);
        assertThat(top.totalAsset()).isEqualTo(40_000_000L + 26_000_000L + 11_250_000L);
        assertThat(top.profit()).isEqualTo(top.totalAsset() - 100_000_000L);
        assertThat(top.returnRate()).isEqualByComparingTo(firstRow.getFinalReturnRate());
        assertThat(top.stock()).isEqualTo(new ListedStock(stockA, "에이전자"));
        assertThat(top.holdings()).containsExactly(
                new ResultHolding(stockA, "에이전자", 1, 2_500, 26_000_000),
                new ResultHolding(stockB, "비상사", 2, 1_250, 11_250_000));
        assertThat(view.players().get(1).holdings()).isEmpty();
        assertThat(view.players().get(1).stock()).isEqualTo(new ListedStock(stockB, "비상사"));
    }

    @Test
    @DisplayName("공동 순위는 같은 순위로 표시하고 상장 일시가 이른 참여자를 먼저 나열한다")
    void tiedRankOrder() {
        League league = league();
        Player laterListed = player(league, STARTED_AT.minusHours(1));
        Player earlierListed = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(3));
        startAndEnd(league, laterListed, earlierListed, third);
        LeagueResult result = result(league);
        // 저장 순서(id)와 표시 순서가 반대가 되도록 상장이 늦은 참여자를 먼저 저장한다
        resultRow(result, third, 3, 90_000_000);
        resultRow(result, laterListed, 1, 100_000_000);
        resultRow(result, earlierListed, 1, 100_000_000);
        entityManager.flush();
        entityManager.clear();

        LeagueResultView view = useCase.getResult(third.getMemberId(), league.getId());

        assertThat(view.players()).extracting(ResultPlayer::playerId, ResultPlayer::rank)
                .containsExactly(tuple(earlierListed.getId(), 1), tuple(laterListed.getId(), 1),
                        tuple(third.getId(), 3));
    }

    @Test
    @DisplayName("본인의 거래일별 현금·보유 주식 평가금액·총자산 추이를 1~7일차 순으로 공개한다")
    void myDailyAssets() {
        League league = league();
        Player me = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        startAndEnd(league, me, other, third);
        LeagueResult result = result(league);
        resultRow(result, me, 1, 107_000_000);
        resultRow(result, other, 2, 100_000_000);
        resultRow(result, third, 3, 90_000_000);
        List<DailyAssetSnapshot> snapshots = new ArrayList<>();
        for (int day = 7; day >= 1; day--) {
            snapshots.add(DailyAssetSnapshot.of(league.getId(), day, me.getId(), 100_000_000,
                    day * 1_000_000L, 100_000_000 + day * 1_000_000L));
            snapshots.add(DailyAssetSnapshot.of(league.getId(), day, other.getId(), 100_000_000,
                    0, 100_000_000));
        }
        snapshots.forEach(entityManager::persist);
        entityManager.flush();
        entityManager.clear();

        LeagueResultView view = useCase.getResult(me.getMemberId(), league.getId());

        assertThat(view.myDailyAssets()).extracting(DailyAsset::tradingDay)
                .containsExactly(1, 2, 3, 4, 5, 6, 7);
        assertThat(view.myDailyAssets().get(0))
                .isEqualTo(new DailyAsset(1, 100_000_000, 1_000_000, 101_000_000));
        // 마지막 거래일 값은 최종 결과와 같다
        DailyAsset last = view.myDailyAssets().get(6);
        ResultPlayer mine = view.players().stream().filter(ResultPlayer::me).findFirst()
                .orElseThrow();
        assertThat(last.totalAsset()).isEqualTo(mine.totalAsset());
    }

    @Test
    @DisplayName("종료 후 탈퇴한 참여자는 확정 결과를 유지하고 표시 이름은 '탈퇴한 사용자'다")
    void withdrawnAfterEndShownAsWithdrawn() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player withdrawnAtEnd = player(league, STARTED_AT.minusHours(2));
        Player withdrawnLater = player(league, STARTED_AT.minusHours(1));
        long stockId = stock(league, withdrawnAtEnd, "탈퇴종목");
        startAndEnd(league, viewer, withdrawnAtEnd, withdrawnLater);
        LeagueResult result = result(league);
        resultStock(result, stockId, 10_000);
        resultRow(result, withdrawnAtEnd, 1, 80_000_000, holding(stockId, 3_000, 30_000_000));
        resultRow(result, viewer, 2, 100_000_000);
        resultRow(result, withdrawnLater, 3, 90_000_000);
        withdrawnAtEnd.withdraw(ENDS_AT);
        withdrawnLater.withdraw(ENDS_AT.plusDays(3));
        entityManager.merge(withdrawnAtEnd);
        entityManager.merge(withdrawnLater);
        entityManager.flush();
        entityManager.clear();

        LeagueResultView view = useCase.getResult(viewer.getMemberId(), league.getId());

        assertThat(view.players()).extracting(ResultPlayer::playerId, ResultPlayer::rank,
                        ResultPlayer::name, ResultPlayer::totalAsset)
                .containsExactly(
                        tuple(withdrawnAtEnd.getId(), 1, Player.WITHDRAWN_DISPLAY_NAME,
                                110_000_000L),
                        tuple(viewer.getId(), 2, "회원" + viewer.getMemberId(), 100_000_000L),
                        tuple(withdrawnLater.getId(), 3, Player.WITHDRAWN_DISPLAY_NAME,
                                90_000_000L));
        assertThat(view.players().get(0).holdings())
                .containsExactly(new ResultHolding(stockId, "탈퇴종목", 1, 3_000, 30_000_000));
        // 저장된 표시 이름은 그대로다
        assertThat(entityManager.getEntityManager().createQuery(
                        "select p.displayName from LeagueResultPlayer p where p.playerId = :p",
                        String.class)
                .setParameter("p", withdrawnAtEnd.getId()).getSingleResult())
                .isEqualTo("회원" + withdrawnAtEnd.getMemberId());
    }

    @Test
    @DisplayName("종료 전 탈퇴자는 결과 목록에 나오지 않고, 그가 상장한 종목의 종료 평가 가격은 남는다")
    void withdrawnBeforeEndExcluded() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player withdrawnBefore = player(league, STARTED_AT.minusHours(1));
        final long stockId = stock(league, withdrawnBefore, "탈퇴종목");
        startAndEnd(league, viewer, other, withdrawnBefore);
        withdrawnBefore.withdraw(ENDS_AT.minusDays(1));
        entityManager.merge(withdrawnBefore);
        // 결과 산정(LEA-13)은 종료 전 탈퇴자의 결과 행을 만들지 않는다
        LeagueResult result = result(league);
        resultStock(result, stockId, 10_000);
        resultRow(result, viewer, 1, 100_000_000);
        resultRow(result, other, 2, 90_000_000);
        entityManager.flush();
        entityManager.clear();

        LeagueResultView view = useCase.getResult(viewer.getMemberId(), league.getId());

        assertThat(view.players()).extracting(ResultPlayer::playerId)
                .containsExactly(viewer.getId(), other.getId());
        assertThat(view.stocks()).containsExactly(new ResultStock(stockId, "탈퇴종목", 10_000));
    }

    @Test
    @DisplayName("최종 결과는 영구 보관되어 시간이 지나도, 다른 참여자가 탈퇴해도 조회할 수 있다")
    void resultKeptPermanently() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        startAndEnd(league, viewer, other, third);
        LeagueResult result = result(league);
        resultRow(result, viewer, 1, 100_000_000);
        resultRow(result, other, 2, 90_000_000);
        resultRow(result, third, 3, 80_000_000);
        other.withdraw(ENDS_AT.plusMonths(6));
        entityManager.merge(other);
        entityManager.flush();
        entityManager.clear();

        clock.setTo(ENDS_AT.plusYears(1));
        LeagueResultView view = useCase.getResult(viewer.getMemberId(), league.getId());

        assertThat(view.players()).extracting(ResultPlayer::playerId, ResultPlayer::totalAsset)
                .containsExactly(tuple(viewer.getId(), 100_000_000L),
                        tuple(other.getId(), 90_000_000L), tuple(third.getId(), 80_000_000L));
    }

    @Test
    @DisplayName("종료 상태 전에는 아직 종료되지 않은 리그로, 종료 상태에서 결과 집계 전에는 결과 집계 중으로 거절한다")
    void notEndedOrCalculating() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        league.start(List.of(viewer, other, third), STARTED_AT);
        entityManager.merge(league);
        entityManager.flush();
        entityManager.clear();

        // 종료 시각이 지나도 종료 상태로 전환되기 전에는 아직 종료되지 않은 리그다
        clock.setTo(ENDS_AT);
        assertThatThrownBy(() -> useCase.getResult(viewer.getMemberId(), league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_NOT_ENDED);

        entityManager.find(League.class, league.getId()).end(ENDS_AT);
        entityManager.flush();
        entityManager.clear();
        assertThatThrownBy(() -> useCase.getResult(viewer.getMemberId(), league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_RESULT_CALCULATING);
    }

    @Test
    @DisplayName("대기실의 결과는 아직 종료되지 않은 리그로 거절한다")
    void notEndedWaitingRoom() {
        League league = league();
        Player viewer = player(league, CREATED_AT);
        entityManager.flush();

        assertThatThrownBy(() -> useCase.getResult(viewer.getMemberId(), league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_NOT_ENDED);
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 결과를 조회할 수 없고, 없는 리그도 같은 권한 없음으로 응답한다")
    void forbiddenForNonPlayer() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        startAndEnd(league, viewer, other, third);
        LeagueResult result = result(league);
        resultRow(result, viewer, 1, 100_000_000);
        entityManager.flush();

        assertThatThrownBy(() -> useCase.getResult(++memberSeq, league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> useCase.getResult(viewer.getMemberId(), Long.MAX_VALUE))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("종료된 리그인데 결과가 없으면 데이터 오류로 실패한다")
    void missingResultOfEndedLeague() {
        League league = league();
        Player viewer = player(league, STARTED_AT.minusHours(3));
        Player other = player(league, STARTED_AT.minusHours(2));
        Player third = player(league, STARTED_AT.minusHours(1));
        startAndEnd(league, viewer, other, third);
        entityManager.flush();

        assertThatThrownBy(() -> useCase.getResult(viewer.getMemberId(), league.getId()))
                .isInstanceOf(NaspiRuntimeException.class);
    }

    private League league() {
        return entityManager.persist(League.create(LeagueName.of("결과 리그"),
                InviteCode.of(String.format("RES%04d", ++inviteSeq)), CREATED_AT));
    }

    private Player player(League league, LocalDateTime listedAt) {
        Player player = Player.enter(league.getId(), ++memberSeq, CREATED_AT);
        player.completeListing(listedAt);
        return entityManager.persist(player);
    }

    /** 같은 리그 종목끼리 색이 겹치지 않도록 1~10을 차례로 쓴다. */
    private int colorSeq;

    private int nextColor() {
        return colorSeq++ % 10 + 1;
    }

    private long stock(League league, Player lister, String name) {
        Stock stock = Stock.list(league.getId(), lister.getId(), StockName.of(name),
                StockDescription.of("소개"), nextColor());
        return entityManager.persistAndGetId(stock, Long.class);
    }

    private void startAndEnd(League league, Player... players) {
        league.start(List.of(players), STARTED_AT);
        league.end(ENDS_AT);
    }

    private LeagueResult result(League league) {
        return entityManager.persist(LeagueResult.of(league.getId(), ENDS_AT.plusMinutes(1)));
    }

    private void resultStock(LeagueResult result, long stockId, long price) {
        entityManager.persist(LeagueResultStock.of(result.getId(), result.getLeagueId(), stockId,
                price));
    }

    private LeagueResultPlayer resultRow(LeagueResult result, Player player, int rank, long cash,
            FinalHolding... holdings) {
        long totalAsset = cash;
        for (FinalHolding holding : holdings) {
            totalAsset += holding.valuation();
        }
        long profit = totalAsset - 100_000_000L;
        BigDecimal returnRate = BigDecimal.valueOf(profit, 6).setScale(1, RoundingMode.HALF_UP);
        FinalAsset asset = new FinalAsset(player.getId(), cash, totalAsset, profit, returnRate,
                List.of(holdings));
        LeagueResultPlayer row = entityManager.persist(LeagueResultPlayer.of(result.getId(),
                result.getLeagueId(), new Ranked<>(rank, asset), "회원" + player.getMemberId()));
        for (FinalHolding holding : holdings) {
            entityManager.persist(LeagueResultHolding.of(row.getId(), result.getLeagueId(),
                    holding));
        }
        return row;
    }

    private static FinalHolding holding(long stockId, long quantity, long valuation) {
        return new FinalHolding(stockId, quantity, valuation);
    }
}
