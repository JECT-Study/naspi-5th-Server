package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.asset.application.AssetQueryService;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.global.exception.NaspiRuntimeException;
import kr.ject.naspi.league.application.DailyRankingView.RankedPlayer;
import kr.ject.naspi.league.domain.DailyAssetSnapshot;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.league.domain.TradingDay;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.infra.LocalStockSnapshotCache;
import kr.ject.naspi.member.application.MemberService;
import kr.ject.naspi.member.domain.Member;
import kr.ject.naspi.member.domain.MemberName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 일일 랭킹 조회(LEA-19). 거래일과 거래일별 자산 집계 행을 직접 저장하고 조회 결과를 확인한다.
 *
 * <p>리그는 2026-11-16 15:00에 시작한다. 1일차는 11-17 09:00까지, n일차는 (11-15 + n) 09:00부터다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({DailyRankingQueryUseCase.class, LeagueQueryService.class, MemberService.class,
        StockQueryService.class, LocalStockSnapshotCache.class, AssetQueryService.class,
        MutableClock.Config.class})
class DailyRankingQueryUseCaseTest {

    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 16, 10, 0);
    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 11, 16, 15, 0);
    private static final LocalDateTime ENDS_AT = LocalDateTime.of(2026, 11, 23, 9, 0);

    @Autowired
    private DailyRankingQueryUseCase useCase;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private MutableClock clock;

    private long kakaoId = 1000L;
    private int inviteSeq = 0;
    private int colorSeq = 0;

    @Test
    @DisplayName("직전 거래일 종료 시점의 총자산이 높은 순서로 순위를 산정한다")
    void rankByPreviousDayTotalAsset() {
        League league = league();
        Player first = player(league, "가", STARTED_AT.minusHours(3));
        Player second = player(league, "나", STARTED_AT.minusHours(2));
        Player third = player(league, "다", STARTED_AT.minusHours(1));
        stock(league, first, "가전자");
        stock(league, second, "나바이오");
        stock(league, third, "다케미칼");
        start(league, first, second, third);
        // 1일차 순위는 가 > 나 > 다, 2일차 순위는 다 > 가 > 나
        closeDay(league, 1);
        snapshot(league, 1, first, 120_000_000);
        snapshot(league, 1, second, 110_000_000);
        snapshot(league, 1, third, 100_000_000);
        closeDay(league, 2);
        snapshot(league, 2, first, 105_000_000);
        snapshot(league, 2, second, 95_000_000);
        snapshot(league, 2, third, 130_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 18, 15, 0));

        DailyRankingView view = useCase.getDailyRanking(second.getMemberId(), league.getId());

        assertThat(view.leagueId()).isEqualTo(league.getId());
        assertThat(view.published()).isTrue();
        assertThat(view.tradingDay()).isEqualTo(2);
        assertThat(view.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(view.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank,
                        RankedPlayer::name, RankedPlayer::stockName, RankedPlayer::totalAsset,
                        RankedPlayer::me)
                .containsExactly(
                        tuple(third.getId(), 1, "다", "다케미칼", 130_000_000L, false),
                        tuple(first.getId(), 2, "가", "가전자", 105_000_000L, false),
                        tuple(second.getId(), 3, "나", "나바이오", 95_000_000L, true));
    }

    @Test
    @DisplayName("유동성 봇은 일일 랭킹 산정 및 공개 대상에서 제외된다")
    void excludesBot() {
        League league = league();
        Player first = player(league, "가", STARTED_AT.minusHours(3));
        Player second = player(league, "나", STARTED_AT.minusHours(2));
        Player third = player(league, "다", STARTED_AT.minusHours(1));
        start(league, first, second, third);
        // 시작 후 생긴 유동성 봇은 거래일별 자산 집계에 기록되지 않으므로 랭킹에 나타나지 않는다
        entityManager.persist(Player.createBot(league.getId(), STARTED_AT));
        closeDay(league, 1);
        snapshot(league, 1, first, 110_000_000);
        snapshot(league, 1, second, 100_000_000);
        snapshot(league, 1, third, 90_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));

        DailyRankingView view = useCase.getDailyRanking(first.getMemberId(), league.getId());

        assertThat(view.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank)
                .containsExactly(tuple(first.getId(), 1), tuple(second.getId(), 2),
                        tuple(third.getId(), 3));
    }

    @Test
    @DisplayName("총자산이 같으면 공동 순위이고, 다음 순위는 해당 순위에 동점자 수를 더해 산정한다")
    void tiedRanksSkipNext() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(4));
        Player b = player(league, "나", STARTED_AT.minusHours(3));
        Player c = player(league, "다", STARTED_AT.minusHours(2));
        Player d = player(league, "라", STARTED_AT.minusHours(1));
        start(league, a, b, c, d);
        closeDay(league, 1);
        snapshot(league, 1, a, 110_000_000);
        snapshot(league, 1, b, 110_000_000);
        snapshot(league, 1, c, 100_000_000);
        snapshot(league, 1, d, 90_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));

        DailyRankingView view = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(view.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank)
                .containsExactly(tuple(a.getId(), 1), tuple(b.getId(), 1), tuple(c.getId(), 3),
                        tuple(d.getId(), 4));
    }

    @Test
    @DisplayName("공동 순위인 경우 상장 일시가 이른 참여자를 먼저 표시하고, 상장 일시가 같으면 플레이어 ID 순이다")
    void tieOrderByListedAt() {
        League league = league();
        LocalDateTime sameListedAt = STARTED_AT.minusHours(1);
        Player laterListed = player(league, "가", STARTED_AT.minusMinutes(30));
        Player sameFirst = player(league, "나", sameListedAt);
        Player sameSecond = player(league, "다", sameListedAt);
        Player earliest = player(league, "라", STARTED_AT.minusHours(5));
        start(league, laterListed, sameFirst, sameSecond, earliest);
        closeDay(league, 1);
        snapshot(league, 1, laterListed, 100_000_000);
        snapshot(league, 1, sameSecond, 100_000_000);
        snapshot(league, 1, sameFirst, 100_000_000);
        snapshot(league, 1, earliest, 100_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));

        DailyRankingView view = useCase.getDailyRanking(laterListed.getMemberId(),
                league.getId());

        assertThat(view.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank)
                .containsExactly(tuple(earliest.getId(), 1), tuple(sameFirst.getId(), 1),
                        tuple(sameSecond.getId(), 1), tuple(laterListed.getId(), 1));
    }

    @Test
    @DisplayName("수익률은 거래일 종료 시점 총자산에 자산 조회의 총자산 수익률 기준을 적용한다 (음수는 절댓값 기준 반올림)")
    void returnRateFromSnapshotTotal() {
        League league = league();
        Player up = player(league, "가", STARTED_AT.minusHours(3));
        Player flat = player(league, "나", STARTED_AT.minusHours(2));
        Player down = player(league, "다", STARTED_AT.minusHours(1));
        start(league, up, flat, down);
        closeDay(league, 1);
        snapshot(league, 1, up, 112_350_000);
        snapshot(league, 1, flat, 100_000_000);
        snapshot(league, 1, down, 87_650_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));

        DailyRankingView view = useCase.getDailyRanking(up.getMemberId(), league.getId());

        assertThat(view.players()).extracting(RankedPlayer::returnRate)
                .containsExactly(new BigDecimal("12.4"), new BigDecimal("0.0"),
                        new BigDecimal("-12.4"));
    }

    @Test
    @DisplayName("첫 순위 공개 전(대기실, 첫 거래일)에는 순위를 공개하지 않는다")
    void notPublishedBeforeFirstDayEnds() {
        League waiting = league();
        Player waiter = player(waiting, "가", CREATED_AT);
        flushAndClear();
        clock.setTo(CREATED_AT.plusHours(1));

        assertNotPublished(useCase.getDailyRanking(waiter.getMemberId(), waiting.getId()),
                waiting.getId());

        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        flushAndClear();
        clock.setTo(STARTED_AT);
        assertNotPublished(useCase.getDailyRanking(a.getMemberId(), league.getId()),
                league.getId());
        clock.setTo(LocalDateTime.of(2026, 11, 17, 8, 59, 59));
        assertNotPublished(useCase.getDailyRanking(a.getMemberId(), league.getId()),
                league.getId());
    }

    @Test
    @DisplayName("00:00~09:00 사이에 시작한 리그도 첫 거래일에는 순위를 공개하지 않는다")
    void notPublishedOnFirstDayStartedBeforeNine() {
        LocalDateTime startedAt = LocalDateTime.of(2026, 11, 16, 0, 30);
        League league = league();
        Player a = player(league, "가", startedAt.minusMinutes(3));
        Player b = player(league, "나", startedAt.minusMinutes(2));
        Player c = player(league, "다", startedAt.minusMinutes(1));
        start(league, startedAt, a, b, c);
        flushAndClear();

        clock.setTo(LocalDateTime.of(2026, 11, 16, 8, 59, 59));
        assertNotPublished(useCase.getDailyRanking(a.getMemberId(), league.getId()),
                league.getId());
        clock.setTo(LocalDateTime.of(2026, 11, 17, 8, 59, 59));
        assertNotPublished(useCase.getDailyRanking(a.getMemberId(), league.getId()),
                league.getId());
    }

    @Test
    @DisplayName("첫 거래일 종료 후 다음 거래일 오전 9시 KST에 첫 순위를 공개한다")
    void firstPublishedAtSecondDay0900() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        closeDay(league, 1);
        snapshot(league, 1, a, 100_000_000);
        snapshot(league, 1, b, 101_000_000);
        snapshot(league, 1, c, 99_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 9, 0));

        DailyRankingView view = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(view.published()).isTrue();
        assertThat(view.tradingDay()).isEqualTo(1);
        assertThat(view.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(view.players()).extracting(RankedPlayer::playerId)
                .containsExactly(b.getId(), a.getId(), c.getId());
    }

    @Test
    @DisplayName("매 거래일 오전 9시 KST에 직전 거래일의 집계 결과로 갱신한다")
    void refreshedAt0900() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        closeDay(league, 1);
        snapshot(league, 1, a, 110_000_000);
        snapshot(league, 1, b, 100_000_000);
        snapshot(league, 1, c, 90_000_000);
        flushAndClear();

        clock.setTo(LocalDateTime.of(2026, 11, 18, 8, 59, 59));
        DailyRankingView before = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(before.tradingDay()).isEqualTo(1);
        assertThat(before.players()).extracting(RankedPlayer::playerId)
                .containsExactly(a.getId(), b.getId(), c.getId());

        // 3일차 09:00 거래일 전환으로 2일차가 마감되고 집계가 저장된다
        closeDay(league, 2);
        snapshot(league, 2, a, 90_000_000);
        snapshot(league, 2, b, 100_000_000);
        snapshot(league, 2, c, 110_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 18, 9, 0));
        DailyRankingView after = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(after.tradingDay()).isEqualTo(2);
        assertThat(after.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(after.players()).extracting(RankedPlayer::playerId)
                .containsExactly(c.getId(), b.getId(), a.getId());
    }

    @Test
    @DisplayName("7일차에는 6일차 종료 시점 집계로 순위를 보여 준다")
    void lastDayShowsSixthDay() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        for (int day = 1; day <= 6; day++) {
            closeDay(league, day);
        }
        snapshot(league, 6, a, 90_000_000);
        snapshot(league, 6, b, 100_000_000);
        snapshot(league, 6, c, 110_000_000);
        flushAndClear();
        clock.setTo(ENDS_AT.minusSeconds(1));

        DailyRankingView view = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(view.tradingDay()).isEqualTo(6);
        assertThat(view.players()).extracting(RankedPlayer::playerId)
                .containsExactly(c.getId(), b.getId(), a.getId());
    }

    @Test
    @DisplayName("오전 9시 이후 새 집계가 끝나기 전까지는 이전 순위를 유지하고, 집계가 끝나면 갱신한다")
    void keepsPreviousRankingUntilNewSnapshot() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        closeDay(league, 1);
        snapshot(league, 1, a, 110_000_000);
        snapshot(league, 1, b, 100_000_000);
        snapshot(league, 1, c, 90_000_000);
        flushAndClear();

        // 3일차 09:00, 2일차 마감 전 → 1일차 집계 유지
        clock.setTo(LocalDateTime.of(2026, 11, 18, 9, 0));
        DailyRankingView pending = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(pending.published()).isTrue();
        assertThat(pending.tradingDay()).isEqualTo(1);
        assertThat(pending.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(pending.players()).extracting(RankedPlayer::playerId)
                .containsExactly(a.getId(), b.getId(), c.getId());

        // 2일차 마감·집계 후 → 2일차 집계로 갱신
        closeDay(league, 2);
        snapshot(league, 2, a, 90_000_000);
        snapshot(league, 2, b, 100_000_000);
        snapshot(league, 2, c, 110_000_000);
        flushAndClear();
        DailyRankingView refreshed = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(refreshed.tradingDay()).isEqualTo(2);
        assertThat(refreshed.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(refreshed.players()).extracting(RankedPlayer::playerId)
                .containsExactly(c.getId(), b.getId(), a.getId());
    }

    @Test
    @DisplayName("거래일 전환이 여러 날 밀려도 새 집계가 끝나기 전까지는 마감된 최신 거래일의 순위를 유지한다")
    void keepsLatestClosedRankingWhenChangesPileUp() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        closeDay(league, 1);
        snapshot(league, 1, a, 110_000_000);
        snapshot(league, 1, b, 100_000_000);
        snapshot(league, 1, c, 90_000_000);
        flushAndClear();

        // 4일차 10:00, 2·3일차 모두 마감 전 → 1일차 집계 유지
        clock.setTo(LocalDateTime.of(2026, 11, 19, 10, 0));
        DailyRankingView pending = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(pending.published()).isTrue();
        assertThat(pending.tradingDay()).isEqualTo(1);
        assertThat(pending.tradingDate()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(pending.players()).extracting(RankedPlayer::playerId)
                .containsExactly(a.getId(), b.getId(), c.getId());

        // 밀린 전환 중 2일차만 마감 → 2일차 집계
        closeDay(league, 2);
        snapshot(league, 2, a, 90_000_000);
        snapshot(league, 2, b, 110_000_000);
        snapshot(league, 2, c, 100_000_000);
        flushAndClear();
        DailyRankingView partial = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(partial.tradingDay()).isEqualTo(2);
        assertThat(partial.players()).extracting(RankedPlayer::playerId)
                .containsExactly(b.getId(), c.getId(), a.getId());
    }

    @Test
    @DisplayName("2일차 오전 9시 이후 첫 거래일 집계가 끝나기 전에는 순위를 공개하지 않고, 집계가 끝나면 공개한다")
    void notPublishedUntilFirstSnapshot() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        flushAndClear();

        clock.setTo(LocalDateTime.of(2026, 11, 17, 9, 0));
        assertNotPublished(useCase.getDailyRanking(a.getMemberId(), league.getId()),
                league.getId());

        closeDay(league, 1);
        snapshot(league, 1, a, 100_000_000);
        snapshot(league, 1, b, 110_000_000);
        snapshot(league, 1, c, 90_000_000);
        flushAndClear();
        DailyRankingView view = useCase.getDailyRanking(a.getMemberId(), league.getId());
        assertThat(view.published()).isTrue();
        assertThat(view.tradingDay()).isEqualTo(1);
        assertThat(view.players()).extracting(RankedPlayer::playerId)
                .containsExactly(b.getId(), a.getId(), c.getId());
    }

    @Test
    @DisplayName("순위 산정 전에 탈퇴한 참여자는 산정에서 제외한다 (거래일 종료 뒤 집계 전에 탈퇴한 경우 포함)")
    void excludesPlayersWithdrawnBeforeRanking() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(4));
        Player beforeEnd = player(league, "나", STARTED_AT.minusHours(3));
        Player beforeSnapshot = player(league, "다", STARTED_AT.minusHours(2));
        Player d = player(league, "라", STARTED_AT.minusHours(1));
        start(league, a, beforeEnd, beforeSnapshot, d);
        closeDay(league, 1);
        snapshot(league, 1, a, 120_000_000);
        snapshot(league, 1, beforeEnd, 0);
        snapshot(league, 1, beforeSnapshot, 0);
        snapshot(league, 1, d, 100_000_000);
        beforeEnd.withdraw(LocalDateTime.of(2026, 11, 17, 8, 59, 59));
        beforeSnapshot.withdraw(LocalDateTime.of(2026, 11, 17, 9, 0, 1));
        entityManager.merge(beforeEnd);
        entityManager.merge(beforeSnapshot);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 13, 0));

        DailyRankingView view = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(view.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank)
                .containsExactly(tuple(a.getId(), 1), tuple(d.getId(), 2));
    }

    @Test
    @DisplayName("순위 산정 뒤에 탈퇴한 참여자는 다음 갱신까지 순위를 유지하고 이름만 '탈퇴한 사용자'로 바뀌며, 다음 산정부터 제외된다")
    void keepsPlayersWithdrawnAfterRankingUntilNextRefresh() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player withdrawn = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, withdrawn, c);
        closeDay(league, 1);
        snapshot(league, 1, withdrawn, 130_000_000);
        snapshot(league, 1, a, 120_000_000);
        snapshot(league, 1, c, 110_000_000);
        withdrawn.withdraw(LocalDateTime.of(2026, 11, 17, 12, 0));
        entityManager.merge(withdrawn);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 13, 0));

        DailyRankingView kept = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(kept.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank,
                        RankedPlayer::name, RankedPlayer::totalAsset)
                .containsExactly(tuple(withdrawn.getId(), 1, "탈퇴한 사용자", 130_000_000L),
                        tuple(a.getId(), 2, "가", 120_000_000L),
                        tuple(c.getId(), 3, "다", 110_000_000L));

        closeDay(league, 2);
        snapshot(league, 2, withdrawn, 0);
        snapshot(league, 2, a, 120_000_000);
        snapshot(league, 2, c, 125_000_000);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 18, 9, 0));
        DailyRankingView refreshed = useCase.getDailyRanking(a.getMemberId(), league.getId());

        assertThat(refreshed.players()).extracting(RankedPlayer::playerId, RankedPlayer::rank)
                .containsExactly(tuple(c.getId(), 1), tuple(a.getId(), 2));
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 일일 랭킹을 조회할 수 없다")
    void rejectsNonParticipant() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));
        long outsider = member("외부인");

        assertThatThrownBy(() -> useCase.getDailyRanking(outsider, league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("리그가 종료 상태이면 일일 랭킹에 접근할 수 없다")
    void rejectsAfterEndsAt() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        league.end(ENDS_AT);
        flushAndClear();
        clock.setTo(ENDS_AT);

        assertThatThrownBy(() -> useCase.getDailyRanking(a.getMemberId(), league.getId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    @Test
    @DisplayName("마감된 직전 거래일에 자산 집계가 없으면 데이터 오류로 실패한다")
    void missingSnapshotOfClosedDay() {
        League league = league();
        Player a = player(league, "가", STARTED_AT.minusHours(3));
        Player b = player(league, "나", STARTED_AT.minusHours(2));
        Player c = player(league, "다", STARTED_AT.minusHours(1));
        start(league, a, b, c);
        closeDay(league, 1);
        flushAndClear();
        clock.setTo(LocalDateTime.of(2026, 11, 17, 10, 0));

        assertThatThrownBy(() -> useCase.getDailyRanking(a.getMemberId(), league.getId()))
                .isInstanceOf(NaspiRuntimeException.class);
    }

    private static void assertNotPublished(DailyRankingView view, long leagueId) {
        assertThat(view.leagueId()).isEqualTo(leagueId);
        assertThat(view.published()).isFalse();
        assertThat(view.tradingDay()).isNull();
        assertThat(view.tradingDate()).isNull();
        assertThat(view.players()).isEmpty();
    }

    private League league() {
        return entityManager.persist(League.create(LeagueName.of("랭킹 리그"),
                InviteCode.of(String.format("RNK%04d", ++inviteSeq)), CREATED_AT));
    }

    private long member(String name) {
        return entityManager.persist(Member.join(kakaoId++, MemberName.of(name), CREATED_AT))
                .getId();
    }

    private Player player(League league, String name, LocalDateTime listedAt) {
        Player player = Player.enter(league.getId(), member(name), CREATED_AT);
        player.completeListing(listedAt);
        return entityManager.persist(player);
    }

    private void stock(League league, Player lister, String name) {
        entityManager.persist(Stock.list(league.getId(), lister.getId(), StockName.of(name),
                StockDescription.of("소개"), colorSeq++ % 10 + 1));
    }

    private void start(League league, Player... players) {
        start(league, STARTED_AT, players);
    }

    private void start(League league, LocalDateTime startedAt, Player... players) {
        league.start(List.of(players), startedAt);
        entityManager.merge(league);
        TradingDay.of(league.getId(), league.tradingSchedule()).forEach(entityManager::persist);
    }

    private void closeDay(League league, int dayNumber) {
        TradingDay day = entityManager.getEntityManager().createQuery(
                        "select d from TradingDay d where d.leagueId = :l and d.dayNumber = :n",
                        TradingDay.class)
                .setParameter("l", league.getId()).setParameter("n", dayNumber)
                .getSingleResult();
        day.close(day.getEndsAt());
    }

    private void snapshot(League league, int day, Player player, long totalAsset) {
        entityManager.persist(DailyAssetSnapshot.of(league.getId(), day, player.getId(),
                totalAsset, 0, totalAsset));
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
