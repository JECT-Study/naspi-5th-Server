package kr.ject.naspi.contents.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.ject.naspi.contents.domain.Disclosure;
import kr.ject.naspi.contents.domain.DisclosureRepository;
import kr.ject.naspi.contents.domain.NewsRepository;
import kr.ject.naspi.contents.domain.NewsStatus;
import kr.ject.naspi.global.exception.ErrorCode;
import kr.ject.naspi.global.exception.NaspiBizException;
import kr.ject.naspi.league.application.LeagueQueryService;
import kr.ject.naspi.market.application.LeagueStock;
import kr.ject.naspi.market.application.StockQueryService;
import org.springframework.stereotype.Service;

/**
 * 공시 목록·상세 조회.
 *
 * <p>정책 (docs/policies/v1/domain/contents.md "공시"·"삭제"): 리그 참여자는 종목에 등록된 공시를 볼 수 있고,
 * 삭제된 공시 원문은 볼 수 없다. 결정 (docs/issues/v1/contents.md CNT-02): 목록은 종목별 최신순 커서 페이징이고,
 * 목록·상세 모두 이미지 전부, 반응, 댓글 수를 준다. 댓글은 목록에 가장 최근 1개, 상세에 전체를 주고, 연결된
 * 뉴스는 상세에만 준다. 리그가 끝난
 * 뒤에도 조회할 수 있다. 뉴스 조회({@link NewsQueryService})와 같은 구조다.
 *
 * <p>이미지 서명 URL 발급(운영에서는 IAM API 호출)이 DB 커넥션을 잡고 있지 않도록 트랜잭션으로 묶지 않는다.
 * 저장소 호출은 각각 읽기만 한다.
 */
@Service
public class DisclosureQueryService {

    /** 한 페이지 기본 개수. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** 한 페이지 최대 개수. */
    public static final int MAX_PAGE_SIZE = 50;

    /**
     * 공시 상세에 주는 뉴스 상태. 생성 중(PENDING)·미생성(SKIPPED) 뉴스는 주지 않는다. 생성 실패(FAILED)는 작성자가
     * 수동 재생성할 수 있도록 준다.
     */
    private static final Set<NewsStatus> SHOWN_NEWS_STATUSES =
            Set.of(NewsStatus.PUBLISHED, NewsStatus.FAILED);

    private final DisclosureRepository disclosureRepository;
    private final ImageService imageService;
    private final DisclosureReactionService reactionService;
    private final DisclosureCommentService commentService;
    private final LeagueQueryService leagueQueryService;
    private final NewsRepository newsRepository;
    private final StockQueryService stockQueryService;

    /**
     * 공시 조회 서비스를 만든다.
     *
     * @param disclosureRepository 공시 저장소
     * @param imageService 이미지 서명 URL 발급
     * @param reactionService 반응 집계
     * @param commentService 댓글 미리보기 조회
     * @param leagueQueryService 플레이어 조회
     * @param newsRepository 뉴스 저장소
     * @param stockQueryService 종목 이름 조회
     */
    public DisclosureQueryService(DisclosureRepository disclosureRepository,
                                  ImageService imageService,
                                  DisclosureReactionService reactionService,
                                  DisclosureCommentService commentService,
                                  LeagueQueryService leagueQueryService,
                                  NewsRepository newsRepository,
                                  StockQueryService stockQueryService) {
        this.disclosureRepository = disclosureRepository;
        this.imageService = imageService;
        this.reactionService = reactionService;
        this.commentService = commentService;
        this.leagueQueryService = leagueQueryService;
        this.newsRepository = newsRepository;
        this.stockQueryService = stockQueryService;
    }

    /**
     * 종목의 공시를 작성 일시 최신순(같으면 ID 내림차순)으로 한 페이지 조회한다. 삭제된 공시는 빠진다.
     *
     * @param memberId 조회하는 회원 ID
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param cursor 이전 페이지의 {@link DisclosurePage#nextCursor()}. 첫 페이지면 null
     * @param size 한 페이지 개수 (1~{@value #MAX_PAGE_SIZE})
     * @return 공시 목록 한 페이지
     * @throws NaspiBizException 리그에 입장하지 않았거나, 종료 시각이 지난 리그이거나, 커서 형식이 올바르지 않은 경우
     */
    public DisclosurePage findByStock(long memberId, long leagueId, long stockId, String cursor,
                                      int size) {
        long playerId = viewerPlayerId(memberId, leagueId);
        ContentCursor after = ContentCursor.decode(cursor, FeedItemType.DISCLOSURE);
        // 다음 페이지가 있는지 알기 위해 1개 더 읽는다
        List<Disclosure> fetched = disclosureRepository.findPublishedInLeague(leagueId, stockId,
                after == null ? null : after.at(), after == null ? Long.MAX_VALUE : after.id(),
                size + 1);
        boolean hasNext = fetched.size() > size;
        List<Disclosure> disclosures = hasNext ? fetched.subList(0, size) : fetched;
        List<DisclosureListItem> items = toListItems(leagueId, playerId, disclosures);
        String nextCursor = hasNext
                ? ContentCursor.of(disclosures.get(disclosures.size() - 1)).encode() : null;
        return new DisclosurePage(items, nextCursor);
    }

    /**
     * 공시를 목록 항목으로 바꾼다. 통합 피드({@link FeedQueryService})도 같은 항목을 쓴다.
     *
     * @param leagueId 리그 ID
     * @param playerId 조회하는 플레이어 ID
     * @param disclosures 공시 목록
     * @return 목록 항목 (공시 순서 유지)
     */
    List<DisclosureListItem> toListItems(long leagueId, long playerId,
                                         List<Disclosure> disclosures) {
        List<Long> ids = disclosures.stream().map(Disclosure::getId).toList();

        // 이미지·반응·댓글은 공시마다 따로 조회하지 않고 페이지 단위로 한 번에 읽는다
        Map<Long, List<ImageUrl>> images = imageService.issueUrls(ids);
        Map<Long, DisclosureReactionSummary> reactions =
                reactionService.summarizeAll(ids, playerId);
        Map<Long, CommentPreview> comments = commentService.previews(leagueId, ids, playerId);
        Map<Long, LeagueStock> stocks = stockQueryService.findAllByLeagueId(leagueId).stream()
                .collect(Collectors.toMap(LeagueStock::stockId, Function.identity()));

        return disclosures.stream()
                .map(d -> {
                    LeagueStock stock = stocks.get(d.getStockId());
                    return new DisclosureListItem(d.getId(), d.getStockId(),
                            stock == null ? null : stock.name(),
                            stock == null ? null : stock.color(),
                            d.getTitle().getValue(), d.getBody().getValue(), d.getTradingDay(),
                            d.getCreatedAt(), d.getAuthorPlayerId(),
                            d.getAuthorPlayerId() == playerId,
                            images.getOrDefault(d.getId(), List.of()),
                            reactions.get(d.getId()), comments.get(d.getId()));
                })
                .toList();
    }

    /**
     * 공시 상세를 조회한다. 공시로 만든 AI 뉴스는 발행됐거나 생성에 실패한 경우에만 생성 상태와 함께 준다.
     *
     * @param memberId 조회하는 회원 ID
     * @param leagueId 리그 ID
     * @param stockId 종목 ID
     * @param disclosureId 공시 ID
     * @return 공시 상세
     * @throws NaspiBizException 리그에 입장하지 않았거나, 종료 시각이 지난 리그이거나, 공시가 없거나 삭제된 경우
     */
    public DisclosureDetail getDetail(long memberId, long leagueId, long stockId,
                                      long disclosureId) {
        long playerId = viewerPlayerId(memberId, leagueId);
        // 경로의 리그·종목에 속하고 삭제되지 않은 공시만 보여준다 (삭제된 공시 원문은 조회 불가)
        Disclosure d = disclosureRepository.findById(disclosureId)
                .filter(found -> found.getLeagueId() == leagueId
                        && found.getStockId() == stockId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new NaspiBizException(ErrorCode.DISCLOSURE_NOT_FOUND));
        Optional<LeagueStock> stock = findStock(leagueId, stockId);
        return new DisclosureDetail(d.getId(), d.getStockId(),
                stock.map(LeagueStock::name).orElse(null),
                stock.map(LeagueStock::color).orElse(null),
                d.getTitle().getValue(), d.getBody().getValue(), d.getTradingDay(),
                d.getCreatedAt(), d.getAuthorPlayerId(), d.getAuthorPlayerId() == playerId,
                imageService.issueUrls(d.getId()),
                reactionService.summarizeAll(List.of(d.getId()), playerId).get(d.getId()),
                commentService.findAll(leagueId, d.getId(), playerId),
                newsRepository.findByDisclosureId(d.getId())
                        .filter(news -> SHOWN_NEWS_STATUSES.contains(news.getStatus()))
                        .map(DisclosureNews::from)
                        .orElse(null));
    }

    private Optional<LeagueStock> findStock(long leagueId, long stockId) {
        return stockQueryService.findAllByLeagueId(leagueId).stream()
                .filter(stock -> stock.stockId() == stockId)
                .findFirst();
    }

    /** 리그 참여자만 공시를 볼 수 있다. 종료 시각이 지난 리그는 결과 페이지 외에 접근할 수 없어 조회할 수 없다. */
    private long viewerPlayerId(long memberId, long leagueId) {
        return leagueQueryService.requireAccessiblePlayer(memberId, leagueId);
    }
}
