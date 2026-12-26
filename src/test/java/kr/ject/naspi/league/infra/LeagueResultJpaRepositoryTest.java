package kr.ject.naspi.league.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.ject.naspi.league.domain.FinalAsset;
import kr.ject.naspi.league.domain.FinalHolding;
import kr.ject.naspi.league.domain.LeagueResult;
import kr.ject.naspi.league.domain.LeagueResultHolding;
import kr.ject.naspi.league.domain.LeagueResultHoldingRepository;
import kr.ject.naspi.league.domain.LeagueResultPlayer;
import kr.ject.naspi.league.domain.LeagueResultPlayerRepository;
import kr.ject.naspi.league.domain.LeagueResultRepository;
import kr.ject.naspi.league.domain.LeagueResultStock;
import kr.ject.naspi.league.domain.LeagueResultStockRepository;
import kr.ject.naspi.league.domain.Ranked;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@DataJpaTest
class LeagueResultJpaRepositoryTest {

    private static final LocalDateTime FINALIZED_AT = LocalDateTime.of(2026, 11, 22, 9, 0);

    @Autowired
    private LeagueResultRepository leagueResultRepository;

    @Autowired
    private LeagueResultPlayerRepository leagueResultPlayerRepository;

    @Autowired
    private LeagueResultHoldingRepository leagueResultHoldingRepository;

    @Autowired
    private LeagueResultStockRepository leagueResultStockRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("리그 결과는 리그당 하나만 저장된다")
    void onePerLeague() {
        leagueResultRepository.save(LeagueResult.of(1L, FINALIZED_AT));
        entityManager.flush();

        assertThat(leagueResultRepository.existsByLeagueId(1L)).isTrue();
        assertThat(leagueResultRepository.existsByLeagueId(2L)).isFalse();
        assertThatThrownBy(() -> {
            leagueResultRepository.save(LeagueResult.of(1L, FINALIZED_AT.plusSeconds(1)));
            entityManager.flush();
        }).isInstanceOfAny(DataIntegrityViolationException.class,
                org.hibernate.exception.ConstraintViolationException.class);
    }

    @Test
    @DisplayName("리그 ID로 리그 결과를, 결과 ID로 참여자 결과·종목 평가를, 참여자 결과 ID로 보유를 조회한다")
    void findResultRows() {
        LeagueResult result = leagueResultRepository.save(LeagueResult.of(1L, FINALIZED_AT));
        LeagueResult otherResult = leagueResultRepository.save(LeagueResult.of(2L, FINALIZED_AT));
        LeagueResultPlayer first = leagueResultPlayerRepository.save(
                resultPlayer(result.getId(), 1L, 10L, 1));
        LeagueResultPlayer second = leagueResultPlayerRepository.save(
                resultPlayer(result.getId(), 1L, 20L, 2));
        LeagueResultPlayer other = leagueResultPlayerRepository.save(
                resultPlayer(otherResult.getId(), 2L, 30L, 1));
        leagueResultHoldingRepository.saveAll(List.of(
                LeagueResultHolding.of(first.getId(), 1L, new FinalHolding(100L, 10, 100_000)),
                LeagueResultHolding.of(second.getId(), 1L, new FinalHolding(100L, 20, 200_000)),
                LeagueResultHolding.of(other.getId(), 2L, new FinalHolding(300L, 30, 300_000))));
        leagueResultStockRepository.saveAll(List.of(
                LeagueResultStock.of(result.getId(), 1L, 100L, 10_000),
                LeagueResultStock.of(otherResult.getId(), 2L, 300L, 10_000)));
        entityManager.flush();
        entityManager.clear();

        assertThat(leagueResultRepository.findByLeagueId(1L)).get()
                .extracting(LeagueResult::getId).isEqualTo(result.getId());
        assertThat(leagueResultRepository.findByLeagueId(3L)).isEmpty();
        assertThat(leagueResultPlayerRepository.findAllByLeagueResultId(result.getId()))
                .extracting(LeagueResultPlayer::getPlayerId)
                .containsExactlyInAnyOrder(10L, 20L);
        assertThat(leagueResultHoldingRepository.findAllByLeagueResultPlayerIdIn(
                        List.of(first.getId(), second.getId())))
                .extracting(LeagueResultHolding::getLeagueResultPlayerId,
                        LeagueResultHolding::getQuantity)
                .containsExactlyInAnyOrder(tuple(first.getId(), 10L), tuple(second.getId(), 20L));
        assertThat(leagueResultStockRepository.findAllByLeagueResultId(result.getId()))
                .extracting(LeagueResultStock::getStockId).containsExactly(100L);
    }

    private static LeagueResultPlayer resultPlayer(long leagueResultId, long leagueId,
            long playerId, int rank) {
        return LeagueResultPlayer.of(leagueResultId, leagueId,
                new Ranked<>(rank, new FinalAsset(playerId, 100_000_000, 100_000_000, 0,
                        BigDecimal.ZERO.setScale(1), List.of())), "회원" + playerId);
    }
}
