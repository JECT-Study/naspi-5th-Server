package kr.ject.naspi.league.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import kr.ject.naspi.asset.application.InitialAssetAllocationService;
import kr.ject.naspi.bot.application.LiquidityBotInitialOrderService;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueDetail.DetailPlayer;
import kr.ject.naspi.league.application.LeagueDetail.PlayerStock;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.market.application.StockListingService;
import kr.ject.naspi.market.application.StockOpeningService;
import kr.ject.naspi.market.application.StockQueryService;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("test")
@DataJpaTest
@Import({LeagueDetailUseCase.class, LeagueQueryService.class, LeagueCreationUseCase.class,
        LeagueService.class, LeagueJoinLimit.class, InviteCodeIssuer.class,
        StockListingService.class, StockQueryService.class, LocalStockSnapshotCache.class,
        MemberService.class, LeagueStartUseCase.class,
        StockOpeningService.class, InitialAssetAllocationService.class,
        MutableClock.Config.class})
class LeagueDetailUseCaseTest {

    /** 리그 시작과 무관한 테스트라 봇 초기 주문 접수는 목으로 대체한다. */
    @MockitoBean
    private LiquidityBotInitialOrderService liquidityBotInitialOrderService;

    private long kakaoId = 1000L;

    @Autowired
    private LeagueDetailUseCase detailUseCase;

    @Autowired
    private LeagueCreationUseCase leagueCreationUseCase;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private LeagueStartUseCase leagueStartUseCase;

    @Autowired
    private StockListingService stockListingService;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private MutableClock clock;

    @Test
    @DisplayName("리그 상세에는 플레이어 목록과 각 참여자의 종목 정보가 함께 담기고, 대기자는 종목이 없다")
    void getDetail() {
        long host = member("방장");
        long guest = member("손님");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피",
                "성장 가능성 무한대");
        JoinedLeague joined = leagueService.join(guest, league.inviteCode());

        LeagueDetail detail = detailUseCase.getDetail(guest, league.leagueId());

        assertThat(detail.startable()).isFalse();
        assertThat(detail.players()).hasSize(2);
        DetailPlayer hostPlayer = detail.players().get(0);
        assertThat(hostPlayer.playerId()).isEqualTo(league.hostPlayerId());
        assertThat(hostPlayer.host()).isTrue();
        assertThat(hostPlayer.listed()).isTrue();
        assertThat(hostPlayer.stock())
                .extracting(PlayerStock::name, PlayerStock::description)
                .containsExactly("나스피", "성장 가능성 무한대");

        DetailPlayer guestPlayer = detail.players().get(1);
        assertThat(guestPlayer.playerId()).isEqualTo(joined.playerId());
        assertThat(guestPlayer.listed()).isFalse();
        assertThat(guestPlayer.stock()).isNull();
    }

    @Test
    @DisplayName("리그 상세에서도 진행 중인 리그의 탈퇴한 참여자는 '탈퇴한 사용자'로 표시되고 종목 정보는 유지된다")
    void detailShowsWithdrawnUser() {
        long host = member("방장");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피", "소개");
        long guest = 0;
        JoinedLeague guestPlayer = null;
        for (int i = 0; i < 2; i++) {
            guest = member("손님");
            guestPlayer = leagueService.join(guest, league.inviteCode());
            stockListingService.list(league.leagueId(), guest, "종목" + i, "소개");
        }
        leagueStartUseCase.start(host, league.leagueId());
        leagueService.recordWithdrawal(guest);
        entityManager.remove(entityManager.find(Member.class, guest));
        entityManager.flush();

        LeagueDetail detail = detailUseCase.getDetail(host, league.leagueId());

        final long withdrawnPlayerId = guestPlayer.playerId();
        DetailPlayer withdrawn = detail.players().stream()
                .filter(player -> player.playerId() == withdrawnPlayerId).findFirst().orElseThrow();
        assertThat(withdrawn.name()).isEqualTo("탈퇴한 사용자");
        assertThat(withdrawn.stock()).isNotNull();
    }

    @Test
    @DisplayName("조회자 없는 리그 상세는 상장을 마친 사용자를 참여자로 보여주고, 모든 플레이어의 me는 false다")
    void getDetailInLeagueAfterListing() {
        long host = member("방장");
        long guest = member("손님");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피", "소개");
        JoinedLeague joined = leagueService.join(guest, league.inviteCode());
        stockListingService.list(league.leagueId(), guest, "손님전자", "손님 소개");

        LeagueDetail detail = detailUseCase.getDetailInLeague(league.leagueId());

        assertThat(detail.players()).extracting(DetailPlayer::me).containsOnly(false);
        DetailPlayer guestPlayer = detail.players().get(1);
        assertThat(guestPlayer.playerId()).isEqualTo(joined.playerId());
        assertThat(guestPlayer.listed()).isTrue();
        assertThat(guestPlayer.listedAt()).isNotNull();
        assertThat(guestPlayer.stock())
                .extracting(PlayerStock::name, PlayerStock::description)
                .containsExactly("손님전자", "손님 소개");
    }

    @Test
    @DisplayName("조회자 없는 리그 상세에서 시작된 리그의 탈퇴한 참여자(회원 ID 없음)도 me가 false다")
    void getDetailInLeagueWithWithdrawnPlayer() {
        long host = member("방장");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피", "소개");
        long guest = 0;
        for (int i = 0; i < 2; i++) {
            guest = member("손님");
            leagueService.join(guest, league.inviteCode());
            stockListingService.list(league.leagueId(), guest, "종목" + i, "소개");
        }
        leagueStartUseCase.start(host, league.leagueId());
        leagueService.recordWithdrawal(guest);
        entityManager.remove(entityManager.find(Member.class, guest));
        entityManager.flush();

        LeagueDetail detail = detailUseCase.getDetailInLeague(league.leagueId());

        assertThat(detail.players()).extracting(DetailPlayer::me).containsOnly(false);
        assertThat(detail.players()).extracting(DetailPlayer::name).contains("탈퇴한 사용자");
    }

    @Test
    @DisplayName("조회자 없는 리그 상세도 없는 리그는 조회할 수 없다")
    void getDetailInLeagueNotFound() {
        assertThatThrownBy(() -> detailUseCase.getDetailInLeague(Long.MAX_VALUE))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_NOT_FOUND);
    }

    @Test
    @DisplayName("리그에 입장하지 않은 회원은 리그 상세를 조회할 수 없다")
    void getDetailByOutsider() {
        CreatedLeague league = leagueCreationUseCase.create(member("방장"), "리그",
                "나스피", "소개");

        assertThatThrownBy(() -> detailUseCase.getDetail(member("외부인"), league.leagueId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("종료 시각부터 리그 상세는 조회할 수 없다 (결과 페이지만 열린다)")
    void endedLeagueBlocked() {
        clock.setTo(LocalDateTime.of(2026, 11, 16, 15, 0));
        long host = member("방장");
        CreatedLeague league = leagueCreationUseCase.create(host, "리그", "나스피", "소개");
        for (int i = 0; i < 2; i++) {
            long guest = member("손님");
            leagueService.join(guest, league.inviteCode());
            stockListingService.list(league.leagueId(), guest, "종목" + i, "소개");
        }
        leagueStartUseCase.start(host, league.leagueId());
        final long outsider = member("외부인");

        clock.setTo(LocalDateTime.of(2026, 11, 23, 8, 59, 59));
        assertThat(detailUseCase.getDetail(host, league.leagueId()).players()).hasSize(3);

        // 종료 처리 전이라도 종료 시각 정각부터 막는다
        clock.setTo(LocalDateTime.of(2026, 11, 23, 9, 0));
        assertThatThrownBy(() -> detailUseCase.getDetail(host, league.leagueId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED);
        // 입장하지 않은 회원에게는 여전히 권한 없음으로 응답한다
        assertThatThrownBy(() -> detailUseCase.getDetail(outsider, league.leagueId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        // 종료 처리 후에도 막는다
        entityManager.find(League.class, league.leagueId()).end(LocalDateTime.now(clock));
        entityManager.flush();
        assertThatThrownBy(() -> detailUseCase.getDetail(host, league.leagueId()))
                .isInstanceOf(NaspiBizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.LEAGUE_ALREADY_ENDED);
    }

    private long member(String name) {
        Member member = entityManager.persist(
                Member.join(kakaoId++, MemberName.of(name), LocalDateTime.now()));
        return member.getId();
    }
}
