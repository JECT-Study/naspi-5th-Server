package kr.ject.naspi.contents.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import kr.ject.naspi.contents.domain.Disclosure;
import kr.ject.naspi.contents.domain.DisclosureBody;
import kr.ject.naspi.contents.domain.DisclosureTitle;
import kr.ject.naspi.contents.domain.News;
import kr.ject.naspi.contents.domain.NewsGenerationResult;
import kr.ject.naspi.contents.domain.NewsGenerator;
import kr.ject.naspi.contents.domain.NewsSentiment;
import kr.ject.naspi.contents.domain.NewsStatus;
import kr.ject.naspi.global.config.ClockConfig;
import kr.ject.naspi.league.application.LeagueTradingService;
import kr.ject.naspi.league.domain.InviteCode;
import kr.ject.naspi.league.domain.League;
import kr.ject.naspi.league.domain.LeagueName;
import kr.ject.naspi.league.domain.Player;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.NewsPriceService;
import kr.ject.naspi.market.application.StockQueryService;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.domain.StockPriceChange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 종목의 뉴스가 동시에 발행되어도 리그 락으로 1건씩 반영되는지, 발행과 주가 반영이 함께 성공·실패하는지 검증한다
 * (MKT-13). 각 발행이 자기 트랜잭션을 커밋해야 하므로 테스트 트랜잭션을 쓰지 않는다.
 */
@ActiveProfiles("test")
@DataJpaTest
@Import({NewsGenerationService.class, NewsPublisher.class, LeagueTradingService.class,
        NewsPriceService.class, NewsPriceConcurrencyTest.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NewsPriceConcurrencyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 10, 0);
    private static final long LISTER = 1L;
    private static final int NEWS_COUNT = 8;

    @TestConfiguration
    static class Config {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST);
        }
    }

    @MockitoBean
    private NewsGenerator newsGenerator;

    @MockitoBean
    private ImageService imageService;

    @MockitoBean
    private StockQueryService stockQueryService;

    @Autowired
    private NewsGenerationService service;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private long leagueId;
    private long stockId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            League league = League.create(LeagueName.of("리그"), InviteCode.of("NEWSAAA"),
                    NOW.minusDays(2));
            entityManager.persist(league);
            entityManager.flush();
            leagueId = league.getId();
            league.start(LongStream.rangeClosed(1, League.MIN_PARTICIPANTS_TO_START)
                    .mapToObj(memberId -> {
                        Player player = Player.enter(leagueId, memberId, NOW.minusDays(2));
                        player.completeListing(NOW.minusDays(2));
                        return player;
                    }).toList(), NOW.minusDays(1));
        });
        stockId = stock(true, 1);
        given(imageService.issueUrls(anyLong())).willReturn(List.of());
        given(newsGenerator.generate(any())).willReturn(new NewsGenerationResult.Generated(
                "제목", "본문", NewsSentiment.POSITIVE, 99, "요약"));
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> List.of("StockPriceChange", "News", "Disclosure",
                "Stock", "League").forEach(entity ->
                entityManager.createQuery("delete from " + entity).executeUpdate()));
    }

    @Test
    @DisplayName("같은 종목에 뉴스가 동시에 발행되어도 1건씩 차례로 반영되어 모든 뉴스가 주가에 반영된다")
    void concurrentNewsAppliedOneByOne() throws Exception {
        List<Long> disclosureIds = new ArrayList<>();
        for (int i = 0; i < NEWS_COUNT; i++) {
            disclosureIds.add(disclosure(stockId));
        }

        runTogether(disclosureIds);

        long expected = Stock.OPENING_PRICE;
        for (int i = 0; i < NEWS_COUNT; i++) {
            expected += expected * 12 / 100 / 100 * 100;
        }
        List<StockPriceChange> changes = changes();
        assertThat(changes).hasSize(NEWS_COUNT);
        assertThat(changes.getFirst().getPriceBefore()).isEqualTo(Stock.OPENING_PRICE);
        for (int i = 1; i < NEWS_COUNT; i++) {
            assertThat(changes.get(i).getPriceBefore())
                    .isEqualTo(changes.get(i - 1).getPriceAfter());
        }
        assertThat(changes.getLast().getPriceAfter()).isEqualTo(expected);
        assertThat(price(stockId)).isEqualTo(expected);
    }

    @Test
    @DisplayName("같은 뉴스의 생성이 동시에 끝나도 주가에는 한 번만 반영된다")
    void sameNewsAppliedOnce() throws Exception {
        long disclosureId = disclosure(stockId);

        runTogether(List.of(disclosureId, disclosureId));

        assertThat(changes()).hasSize(1);
        assertThat(price(stockId)).isEqualTo(112_000);
    }

    @Test
    @DisplayName("주가 반영에 실패하면 뉴스도 발행되지 않는다")
    void publishRollsBackWithPrice() {
        long unopened = stock(false, 2);
        long disclosureId = disclosure(unopened);

        assertThatThrownBy(() -> service.generate(disclosureId))
                .isInstanceOf(IllegalStateException.class);

        NewsStatus status = tx.execute(s -> entityManager.createQuery(
                        "select n.status from News n where n.disclosureId = :d", NewsStatus.class)
                .setParameter("d", disclosureId).getSingleResult());
        assertThat(status).isEqualTo(NewsStatus.PENDING);
        assertThat(changes()).isEmpty();
    }

    /** 모두 준비된 뒤 한꺼번에 생성한다. 이미 결과가 반영된 뉴스의 중복 반영은 거절될 수 있다. */
    private void runTogether(List<Long> disclosureIds) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(disclosureIds.size())) {
            List<Future<?>> futures = new ArrayList<>();
            for (long disclosureId : disclosureIds) {
                futures.add(executor.submit(() -> {
                    start.await();
                    try {
                        service.generate(disclosureId);
                    } catch (IllegalStateException e) {
                        assertThat(e).hasMessageContaining("생성 중인 뉴스가 아닙니다");
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        }
    }

    private long stock(boolean opened, int color) {
        long id = tx.execute(status -> {
            Stock stock = Stock.list(leagueId, LISTER + color, StockName.of("종목" + color),
                    StockDescription.of("소개"), color);
            if (opened) {
                stock.open();
            }
            entityManager.persist(stock);
            return stock.getId();
        });
        given(stockQueryService.findAllByLeagueId(leagueId)).willReturn(List.of(
                new LeagueStock(id, "종목", "소개", color, LISTER, null)));
        return id;
    }

    private long disclosure(long targetStockId) {
        return tx.execute(status -> {
            Disclosure disclosure = Disclosure.publish(leagueId, targetStockId, LISTER,
                    DisclosureTitle.of("제목"), DisclosureBody.of("본문"), 2, NOW);
            entityManager.persist(disclosure);
            entityManager.persist(News.requestFrom(disclosure, NOW, false));
            return disclosure.getId();
        });
    }

    private long price(long id) {
        return tx.execute(status -> entityManager.find(Stock.class, id).getCurrentPrice());
    }

    private List<StockPriceChange> changes() {
        return tx.execute(status -> entityManager.createQuery(
                        "select c from StockPriceChange c order by c.id", StockPriceChange.class)
                .getResultList());
    }
}
