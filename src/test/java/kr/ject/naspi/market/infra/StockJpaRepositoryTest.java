package kr.ject.naspi.market.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.PersistenceException;
import kr.ject.naspi.market.domain.Stock;
import kr.ject.naspi.market.domain.StockDescription;
import kr.ject.naspi.market.domain.StockName;
import kr.ject.naspi.market.domain.StockRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@DataJpaTest
class StockJpaRepositoryTest {

    @Autowired
    private StockRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    @DisplayName("같은 리그 안에서 같은 색을 두 종목에 저장할 수 없다")
    void uniqueLeagueColor() {
        repository.save(stock(1L, 10L, "가나다", 3));
        entityManager.flush();

        assertThatThrownBy(() -> {
            repository.save(stock(1L, 11L, "라마바", 3));
            entityManager.flush();
        }).isInstanceOfAny(DataIntegrityViolationException.class,
                PersistenceException.class);
    }

    @Test
    @DisplayName("다른 리그의 종목은 같은 색을 쓸 수 있다")
    void sameColorInOtherLeague() {
        repository.save(stock(1L, 10L, "가나다", 3));
        repository.save(stock(2L, 20L, "라마바", 3));
        entityManager.flush();
        entityManager.clear();

        assertThat(repository.findAllByLeagueId(1L)).extracting(Stock::getColor)
                .containsExactly(3);
        assertThat(repository.findAllByLeagueId(2L)).extracting(Stock::getColor)
                .containsExactly(3);
    }

    private static Stock stock(long leagueId, long listerPlayerId, String name, int color) {
        return Stock.list(leagueId, listerPlayerId, StockName.of(name),
                StockDescription.of("소개"), color);
    }
}
