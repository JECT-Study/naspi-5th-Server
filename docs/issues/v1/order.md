# [주문] order

> 정책: [docs/policies/v1/order.md](../../policies/v1/domain/order.md)

### ORD-01 시스템은 주문과 종목별 호가창을 정책에 맞는 모델로 관리한다
- Jira: ND-34
- 정책: [order.md#주문](../../policies/v1/domain/order.md#주문), [#체결](../../policies/v1/domain/order.md#체결)
- 내용: 주문(방향, 유형, 가격, 수량, 잔량, 상태, 접수 시각, 거래일), 종목별 호가창 모델
- 완료 조건
  - [X] 수량은 1주 단위 양의 정수, 가격은 100원 이상 100원 단위
  - [X] 주문 상태 전이 정의 (대기, 부분 체결, 체결 완료, 취소, 만료)

### ORD-02 참여자는 가격과 수량을 지정해 지정가 주문을 넣을 수 있다
- Jira: ND-35, ND-73
- 정책: [order.md#주문](../../policies/v1/domain/order.md#주문)
- 선행: ORD-01, MKT-03, AST-03, AST-04
- 완료 조건
  - [X] 거래 가능 상태(자산 배분 완료, 종료 전) 리그에서만 접수
  - [X] 당일 상·하한가 범위 밖 가격은 접수 거절
  - [X] 자산 예약 실패 시 거절
  - [X] 접수 직후 매칭(ORD-03), 미체결 잔량은 대기 주문으로 유지
  - [X] 09:00 정각 이후 접수 주문은 새 거래일 주문
- 진행: `LimitOrderService.placeLimitOrder`(리그 락 → 상·하한가 → 예약 → 호가창 조회 → 저장 → 매칭 → 체결마다 정산·`TradeExecuted` 발행)를 구현했다. 매칭 직후 정산과 이벤트 발행, 자전거래 취소 시 예약 해제까지 이 서비스가 처리한다. 리그 락·거래 가능 상태 확인(`LeagueTradingService.lockForTrading`, 시작 상태만 거래 가능)과 `TradeExecuted` 이벤트 클래스를 만들었다. 접수 서비스는 상위 모듈(league, market, asset)의 Service만 호출한다.
- 진행 (API): `POST /api/leagues/{leagueId}/orders/limit`(`LimitOrderController`)를 만들었다. `OrderPlacementService`가 로그인 회원의 플레이어를 `LeagueQueryService.findPlayerId`로 직접 찾아(리그에 입장하지 않은 회원은 `FORBIDDEN`) `LimitOrderService`에 넘기므로, 요청 본문의 플레이어·회원 ID는 쓰지 않는다.
- 진행 (MKT-06): 거래일은 `LeagueTradingService#requireTradingDayOpened`, 상·하한가는 `StockQueryService#getDailyPriceLimit`로 조회한다. `basePrice` 인자와 임시 기준가를 없앴다

### ORD-03 접수된 주문은 가격·시간 우선 원칙에 따라 상대 주문과 체결된다
- Jira: ND-36, ND-74
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결)
- 선행: ORD-01, AST-05
- 내용: 체결 시 정산(AST-05) 후 `TradeExecuted` 이벤트 발행
- 완료 조건
  - [X] 매수 가격 ≥ 매도 가격일 때 체결
  - [X] 매수는 높은 가격, 매도는 낮은 가격 우선, 같은 가격은 먼저 접수된 주문 우선
  - [X] 체결가 = 먼저 대기 중이던 주문의 가격
  - [X] 부분 체결 지원
  - [X] 체결 1건마다 체결 기록(매수·매도 주문, 종목, 거래일, 가격, 수량, 금액, 일시)을 정산과 같은 트랜잭션에서 저장하고, 수정·삭제하지 않으며 회원을 참조하지 않는다 (ND-74)
  - [X] 종목별·거래일별 체결 수량·금액 합계와 최근 체결 N건 조회를 제공한다 (`TradeQueryService`. 리그 종료 VWAP 규칙은 market MKT-07, 거래량 표시는 market `stock_daily_price`)
- 비고 (asset 구현 시 전달받은 주의사항): 정산 락 순서는 `settle` 한 번 안에서만 보장된다. 접수 때 잡은 예약 락, 한 주문이 여러 상대와 체결될 때의 이전 정산 락과 섞이면 데드락이 가능하므로 리그 단위로 매칭을 직렬화한다.
- 결정: 직렬화는 DB 락으로 한다 (pod가 여러 개여도 동작해야 하므로 JVM 락 불가). 접수·취소 트랜잭션 시작 때 league 행을 `SELECT ... FOR UPDATE`(비관적 락)로 잠근 뒤 호가창 조회, 주문 save, 매칭, 정산을 같은 트랜잭션에서 처리한다.
  - 시간 우선순위는 주문 `id` 순서이므로 save는 반드시 락을 잡은 뒤에 한다 (락 밖에서 save하면 id 순서와 처리 순서가 어긋난다)
  - 락 순서는 리그 락 → asset 락(예약·정산)으로 고정한다
  - 리그 단위인 이유: 호가창은 종목별이지만 현금은 플레이어 단위라 종목별로 쪼개면 asset 락과 데드락 위험이 생긴다
  - league 행 락은 league 모듈이 메서드로 노출한다 (order가 league 하위 모듈이므로 Service 호출 가능)
- 결정: `TradeExecuted`는 `order/application`에 두고 order가 발행한다. market은 이 이벤트를 `market/application`의 UseCase로 구독한다 (UseCase는 하위 모듈 참조 가능). README 이벤트 표(order 발행, market·websocket 구독)와 같다.
- 리뷰 포인트: market UseCase가 order의 이벤트 클래스를 import하므로 order → market(서비스 호출)과 market → order(이벤트) 패키지 순환이 생긴다. 대안은 order가 체결 후 market 서비스를 직접 호출하는 방식(순환 없음, 문서의 market 구독 설명 수정 필요)이다. 팀 리뷰에서 확정한다.

### ORD-04 같은 참여자의 매수·매도 주문끼리는 체결되지 않는다
- Jira: ND-37, ND-135
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결)
- 선행: ORD-03
- 완료 조건
  - [ ] 신규 주문과 본인 대기 주문이 모두 지정가이면 본인 주문을 만난 시점에 추가 체결 탐색을 멈추고, 신규 미체결 잔량은 취소하지 않고 대기 (자산 예약 유지, 이후 다른 참여자의 신규 주문과 체결 가능) (정책 변경으로 재확인 필요)
  - [X] 신규 주문이 시장가이면 신규 주문의 미체결 잔량 취소
  - [X] 기존 대기 주문과 이미 체결된 부분 유지
- 진행: 취소 시 사유 `SELF_TRADE_PREVENTED`와 취소 일시 기록 (`OrderMatcher`). 시장가가 자전거래로 멈추면 시장가 사유보다 우선한다.
- 비고: 정책 변경으로 지정가끼리는 잔량을 취소하지 않으므로 `SELF_TRADE_PREVENTED`는 시장가 주문에만 남는다. 현재 구현은 지정가도 잔량을 취소하므로 `OrderMatcher` 수정이 필요하다

### ORD-05 참여자는 수량만 지정해 최우선 호가 기준 5% 이내에서 즉시 체결되는 시장가 주문을 넣을 수 있다
- Jira: ND-38
- 정책: [order.md#주문](../../policies/v1/domain/order.md#주문)
- 선행: ORD-03, AST-03
- 완료 조건
  - [x] 매수: 최우선 매도 호가 × 1.05, 매도: 최우선 매수 호가 × 0.95를 계산한 뒤 100원 미만 절사
  - [x] 산정한 보호 가격이 당일 상·하한가를 벗어나면 해당 상·하한가 적용
  - [x] 보호 범위는 접수 시 확정, 이후 호가 변동은 반영하지 않음
  - [x] 범위 내 체결 후 잔량 취소, 체결 가능 수량 0이면 전량 취소
  - [x] 매수 시 보호 범위 안 매도 호가를 최우선부터 주문 수량까지 합산하고, 부족한 수량은 보호최고가로 계산한 금액을 현금 예약 (`MarketOrderProtection.buyReservationAmount`, `AssetReservationService.reserveCashAmountForBuy`, AST-03). 체결·취소 후 남은 예약금은 전액 해제 — `./gradlew test --tests "kr.ject.naspi.order.*Market*" --tests "kr.ject.naspi.asset.domain.AccountTest"`
  - [x] 주문에 필요한 자산이 부족하면 수량을 줄이지 않고 거절하고 주문을 남기지 않는다: 매수는 예약 금액이 주문 가능 현금보다 많은 경우, 매도는 주문 수량이 매도 가능 수량(자사주는 최소 유지분 제외)보다 많은 경우 — 같은 테스트
- 결정 (2026-11-28): 정책서 5.3 계산식대로 예약하도록 asset에 금액 단위 예약·해제(`reserveCashAmountForBuy`, `releaseCashAmountForBuy`)를 추가했다 (기존: 보호최고가 × 주문 수량으로 예약해 상대 호가 × 수량만큼 현금이 있어도 거절되는 경우가 있었다). 시장가 매수는 주문에 예약 기준 가격(`reserved_price`)을 남기지 않고, 체결 정산은 체결 가격을 예약 기준 가격으로 쓴다. 자산이 부족하면 지정가와 같이 거절한다 (수량을 줄여 접수하지 않는다). 보호 범위 안 호가가 모자란 수량은 접수한 뒤 매칭에서 잔량 취소한다
- 결정: 상대 호가가 없으면 주문을 저장하고 `CANCELED`/`MARKET_NOT_FILLED`로 전량 취소하며 자산은 예약하지 않는다. 응답에 취소 사유는 넣지 않는다 (ORD-08 상세 조회로 확인). 상·하한가는 market `StockQueryService#getDailyPriceLimit`로 조회한다 (MKT-06)

### ORD-06 주문과 취소가 동시에 몰려도 체결 순서와 자산 정합성이 보장된다
- Jira: ND-39
- 정책: [asset.md#주문-가능-자산-및-정산](../../policies/v1/domain/asset.md#주문-가능-자산-및-정산)
- 선행: ORD-03
- 완료 조건
  - [X] 종목별 매칭을 직렬화하여 체결 순서 보장 (리그 단위로 직렬화하므로 종목별보다 강하게 보장)
  - [X] 취소와 체결이 동시에 요청되면 먼저 확정된 처리 결과 적용
  - [X] 동시 주문으로 예약 자산이 초과 사용되지 않음 (동시성 테스트)
- 결정: 직렬화 방식은 리그 행 DB 락 ([ORD-03](#ord-03-접수된-주문은-가격시간-우선-원칙에-따라-상대-주문과-체결된다) 비고 참고). 종목별이 아닌 리그 단위로 직렬화한다
- 진행: 접수와 취소가 모두 `LeagueTradingService.lockForTrading`을 먼저 잡아 같은 리그의 처리가 차례로 진행된다. 취소는 락을 잡은 뒤 주문을 읽으므로 먼저 커밋된 체결이 반영된 상태를 보고, 이미 체결 완료된 주문이면 상태 오류(`502`)로 거절된다. `LimitOrderConcurrencyTest`가 동시 매수 예약 초과, 같은 주문 동시 취소, 취소·체결 경합, 여러 참여자의 주문·취소 혼합(현금·주식 총량 보존, 예약 = 미체결 주문 잔량)을 검증한다. 접수 순서대로 하나씩 처리하면 같은 가격에서 먼저 접수된 주문부터 전량 체결되고 호가창이 교차하지 않는다는 점은 `OrderMatcherTest#sequentialArrivalKeepsTimePriority`가 검증한다.

### ORD-07 참여자는 자신의 미체결 주문을 취소할 수 있다
- Jira: ND-40, ND-72
- 정책: [order.md#미체결-주문-관리](../../policies/v1/domain/order.md#미체결-주문-관리)
- 선행: ORD-02, AST-06
- 완료 조건
  - [X] 본인 주문의 미체결 잔량만 취소, 예약 자산 해제
  - [X] 가격·수량 변경은 취소 후 신규 주문으로 처리 (새 접수 시각 기준)
- 진행: `POST /api/leagues/{leagueId}/orders/{orderId}/cancel`(`OrderCancelController`) → `LimitOrderService.cancelOrder`. 리그 락 → 주문 행 락(`findWithLockById`) → 취소 → 잔량 예약 해제 순서다. 없는 주문·다른 리그 주문·남의 주문은 모두 `ORDER_NOT_FOUND`(`504`)로 응답해 남의 주문 존재 여부를 알리지 않는다. 체결 완료·취소·만료된 주문은 `INVALID_ORDER_STATUS_TRANSITION`(`502`).
- 결정 (ND-72, PM 확인): 별도 주문 변경(정정) 기능은 두지 않는다. 사용자가 가격·수량을 바꾸려면 취소 API로 기존 주문을 취소한 뒤 지정가 주문 API로 새 주문을 넣는다. 새 주문은 새 접수 시각으로 시간 우선순위가 정해지므로 정책서 §5.6 "변경"과 같다.
- 진행 (취소 사유): 취소 시 사유 `USER_REQUESTED`와 취소 일시(리그 락 뒤 거래 가능 판정 시각) 기록.
- 비고 (asset 구현 시 전달받은 주의사항): asset은 플레이어별 예약 합계만 알므로 같은 주문의 예약을 두 번 해제하지 않도록, order가 주문 행 락으로 상태 전환을 한 번만 처리한다.

### ORD-08 참여자는 자신이 접수한 주문의 접수·체결·취소·대기 내역을 상세 조회할 수 있다
- Jira: ND-41
- 선행: ORD-02, ORD-05, ORD-07, ORD-09
- 정책: [order.md#주문-내역-조회](../../policies/v1/domain/order.md#주문-내역-조회)
- 내용: 주문 1건의 상세 조회. 조회만 담당하며 주문 취소는 ORD-07에서 처리한다. 대기/완료 주문 목록과 평균 체결 단가는 [ORD-13](#ord-13-참여자는-자신의-대기-주문과-완료된-주문-목록을-조회할-수-있다)
- 완료 조건
  - [x] 진행 중인 리그에서 본인이 접수한 주문의 상세만 조회할 수 있어야 한다. 타인의 주문, 대기실, 종료된 리그는 거절하고 거절 사유별 에러 코드를 구분한다 (ORD-02의 리그 상태 검증과 같은 코드)
  - [x] 접수 내역: 종목 이름, 매매 구분, 접수 일시, 주문 유형, 최초 주문 수량. 지정가는 접수 시 지정한 단가를 주문 가격으로 제공하고 시장가는 주문 가격을 제공하지 않는다
  - [x] 체결 내역: 체결 건마다 수량, 단가, 일시, 총 체결 금액(단가 × 수량). 체결 일시와 단가가 모두 같은 체결은 수량을 합산해 1건으로, 하나라도 다르면 나누어 제공한다
  - [x] 체결 내역은 체결 기록(ORD-03, ND-74)을 기준으로 하며 상대방 주문·계정 정보는 제공하지 않는다
  - [x] 취소 내역: 취소가 발생한 경우 취소 수량, 취소 일시, 취소 사유를 제공한다. 거래일 변경으로 만료된 잔여 수량은 취소 수량에 합산한다
  - [x] 취소 사유는 코드(`reason`)와 표시 문구(`reasonMessage`)로 제공한다: 사용자 직접 취소("직접 취소"), 시장가 일부 체결 후 잔량 취소("체결 가능 수량 부족"), 시장가 체결 없이 전량 취소("체결 가능 수량 없음"), 자전거래 방지("내 주문 간 체결 방지", 시장가 주문만, ORD-04), 거래일 변경 만료와 리그 종료("거래일 변경으로 만료", ORD-09·ORD-10). 회원 탈퇴는 본인이 조회할 수 없어 문구가 없다(`null`)
  - [x] 거래일 변경 처리 중 접수 요청한 주문은 취소가 아니라 접수 거절이라 주문 내역에 남지 않는다
  - [x] 대기 내역: 미체결 잔여 수량이 대기 중이면 현재 대기 수량(`최초 주문 수량 - 체결 수량 - 취소 수량`)을 제공하고, 없으면 제공하지 않는다
  - [ ] 접수·체결·취소 처리 중에도 확정된 상태만 조회되고 중간 상태는 노출하지 않는다 (ORD-06). 상대방 회원이 탈퇴해도 본인의 체결 내역 조회에 영향이 없다
  - 진행: 구현 완료(`OrderQueryService`, `REPEATABLE_READ`)와 상대방 탈퇴 테스트(`OrderQueryServiceTest#counterpartyWithdrawn`)는 있다. 중간 상태 미노출은 H2와 PostgreSQL의 격리 동작이 달라 PostgreSQL(Testcontainers)에서 검증하는 후속 Task로 분리한다 (Jira 발급 후 기재)
- 결정: 취소 일시·사유는 `orders`에 컬럼으로 저장한다 (`취소일시`, `취소사유`, ERD 반영 완료). 취소 일시·사유 기록은 취소·만료·시장가 잔량 취소·자전거래 취소 처리에서 함께 채운다. 기록 구현 완료 (`Order.canceledAt`, `Order.cancelReason`, `CancelReason`)
- 결정 (확정)
  - 체결 일시가 같은지는 저장값 그대로 비교하고 응답 일시도 저장값 그대로 내린다 (한 번의 매칭에서 나온 체결은 같은 체결 일시를 가진다)
  - 주문 정정은 별도 기능이 없다 (ND-72). 취소 → 신규 접수로 처리하며 취소 사유는 `USER_REQUESTED`다
  - 취소 사유 표시 문구는 서버가 정책서 문구로 내려준다 (2026-11-28, 기존 "클라이언트 매핑" 결정 변경). 코드는 분기용으로 유지한다
  - 응답의 취소 사유는 5종(`USER_REQUESTED`, `MARKET_PARTIALLY_FILLED`, `MARKET_NOT_FILLED`, `SELF_TRADE_PREVENTED`, `TRADING_DAY_EXPIRED`)만 문서화한다. `LEAGUE_ENDED`, `MEMBER_WITHDRAWN`은 ORD-10/11에서 추가했다
  - 체결 내역은 체결 일시 오름차순(오래된 것 먼저)이다

### ORD-09 지정가 주문의 미체결 잔량은 다음 거래일 09:00에 자동으로 만료된다
- Jira: ND-42
- 정책: [order.md#미체결-주문-관리](../../policies/v1/domain/order.md#미체결-주문-관리)
- 선행: LEA-11, AST-06
- 완료 조건
  - [x] 거래일 전환 UseCase(LEA-11 `TradingDayChangeUseCase`) 호출 시 이전 거래일 지정가 미체결 잔량 만료, 예약 자산 해제
  - [x] 이미 체결된 부분 유지
  - 테스트: `./gradlew test --tests "kr.ject.naspi.order.application.OpenOrderClosing*" --tests "kr.ject.naspi.league.application.TradingDayChange*" --tests "kr.ject.naspi.order.application.TradingDayExpirationConcurrencyTest"`
- 결정: 호가창 거래일 필터 대 락 방식은 방식 A로 확정한다(`213`, MKT-06). 09:00:00 이후 전환 처리 전에는 `requireTradingDayOpened`가 접수를 거절하므로 호가창에는 마감 거래일 이하 주문만 존재하고, 전환은 리그 락 안에서 만료까지 한 트랜잭션으로 끝나므로 새 거래일 주문이 이전 거래일 주문과 체결될 수 없다. 따라서 호가창 조회에 거래일 필터가 필요 없다. 전환 전 구간의 사용자 취소는 허용한다(`USER_REQUESTED`로 기록, 예약 해제 결과는 만료와 같음)
- 진행: `OpenOrderClosingService#expireTradingDay`(마감 거래일 이하 지정가 대기·부분 체결 주문을 `TRADING_DAY_EXPIRED`로 만료, 만료 일시는 새 거래일 시작 시각 09:00:00)와 공통 종료 로직 `OrderExecutionSupport#closeRemaining`(사유만 다른 취소·만료 + 잔여 예약 해제)을 구현했고 `TradingDayChangeUseCase`가 market 호출 다음에 호출한다. 호출자가 리그 락을 잡은 트랜잭션에서 호출해야 하며(`Propagation.MANDATORY`는 트랜잭션 존재만 확인), 만료 대상 조회에 리그 기준 인덱스는 두지 않았다(운영 지표를 보고 추가).
- 위험: 만료 중 예약 해제 오류 등으로 전환이 롤백되면 그 리그는 다음 날 09:00 또는 서버 재기동 때까지 재시도되지 않고, 그동안 방식 A 때문에 신규 주문이 `213`으로 거절된다(LEA-11 market 실패와 같은 성질). 현행 유지하며 로그 경보 후 수동 조치한다. 재시도 주기 단축은 별도 Task 후보.
- 비고 (asset 구현 시 전달받은 주의사항): 해제 중 데이터 오류가 나면 트랜잭션 전체가 롤백되므로, 만료 일괄 처리는 리그 단위 한 트랜잭션으로 처리한다 (리그 락 안에서 끝내 순서를 보장하고, 오류 시 그 리그의 전환이 함께 롤백되어 다음 실행에서 보정된다).
- 확인 결과 (ORD-10, ORD-11 포함): 접수·체결, 사용자 취소, 거래일 만료는 모두 같은 리그 락 안에서 실행되어 직렬화된다. `TradingDayExpirationConcurrencyTest`(취소와 전환을 10라운드 동시 실행)가 예약 이중 해제·음수 예약 없이 통과하고, `OrderJpaRepository.findWithLockById`의 `@Lock`을 임시로 뺀 대조 실험(5회 반복)에서도 통과했다. 즉 `LimitOrderService.cancelOrder`의 주문 행 락은 리그 락과 겹치는 방어적 중복이다. 행 락은 유지하고, ORD-10·ORD-11(ND-43·ND-44)이 리그 락을 잡지 않는 경로를 만들 경우의 락 정책(리그 락을 잡을지, 일괄 조회를 `FOR UPDATE`로 잠글지)과 함께 그때 유지·제거를 결정한다. 일괄 종료 공통 로직은 `OpenOrderClosingService#closeAll`·`OrderExecutionSupport#closeRemaining`를 재사용한다. `OpenOrderClosingService`는 리그 락을 직접 잡지 않으므로(`MANDATORY`는 리그 락 보유를 확인하지 못한다) ND-43·ND-44가 호출 경로의 락을 정해야 한다. ND-43 결론: 리그 종료 취소도 `cancelAllOfLeague`가 `lockForClosing`으로 리그 락을 직접 잡고 행 락은 유지한다([ORD-10](#ord-10-리그가-종료되면-주문-접수가-막히고-모든-미체결-주문이-취소된다) 결정 참고). ND-44 결론: 탈퇴 취소는 `cancelAllOfMember`가 리그별 `lockForClosing`으로 리그 락을 직접 잡고 주문 행 락은 쓰지 않는다 ([ORD-11](#ord-11-회원이-탈퇴하면-참여-중인-모든-리그의-미체결-주문이-취소된다) 결정 참고).

### ORD-10 리그가 종료되면 주문 접수가 막히고 모든 미체결 주문이 취소된다
- Jira: ND-43
- 정책: [order.md#미체결-주문-관리](../../policies/v1/domain/order.md#미체결-주문-관리)
- 선행: LEA-12, AST-06
- 완료 조건
  - [x] 종료 시각 이후 주문 접수·체결 불가
  - [x] 모든 미체결 주문 취소 및 예약 자산 해제 (order 메서드 기준)
- 테스트: `./gradlew test --tests "kr.ject.naspi.order.application.OpenOrderClosing*" --tests "kr.ject.naspi.order.application.LeagueEndOrderConcurrencyTest"`
- 진행: order 메서드 `OpenOrderClosingService#cancelAllOfLeague(leagueId, endedAt)`(`lockForClosing` → 리그 지정가 열린 주문 `LEAGUE_ENDED` 취소·잔여 예약 해제, `MANDATORY`) 완료. LEA-12 리그 종료 UseCase(`LeagueEndUseCase`) 연결 완료(ND-85)
- 결정: 리그 락을 직접 잡고(`lockForClosing`) 주문 행 락은 쓰지 않는다. 취소 시각은 호출자가 넘기는 종료 시각이고, 종료 시각 전 호출은 막지 않는다(LEA-12 책임). 주문을 바꾸는 모든 경로가 리그 락 안에 있어 `LimitOrderService#cancelOrder`의 주문 행 락은 중복 방어로 유지하기로 확정했다. 호출자(LEA-12)는 밀린 거래일 전환을 먼저 끝낸 뒤 이 메서드를 호출하고, 남은 열린 지정가 주문은 거래일 구분 없이 모두 `LEAGUE_ENDED`로 취소한다.

### ORD-11 회원이 탈퇴하면 참여 중인 모든 리그의 미체결 주문이 취소된다
- Jira: ND-44
- 정책: [member.md#회원-탈퇴](../../policies/v1/domain/member.md#회원-탈퇴)
- 선행: MBR-06, ORD-07
- 내용: `MemberWithdrawalUseCase`가 회원 삭제 전 같은 트랜잭션에서 order의 탈퇴 회원 주문 취소를 호출하고, 이어서 asset 현금 폐기(`AssetWithdrawalService.discardCashOfMember`, AST-07)를 호출한다. 주문 취소는 사용자 취소(ORD-07, `LimitOrderService#cancelOrder`)처럼 미체결 잔량의 예약 해제를 포함하므로 따로 해제하지 않는다
- 완료 조건
  - [x] 탈퇴 회원이 참여 중인 모든 리그의 미체결 주문(대기·부분 체결)이 취소되고, 미체결 잔량에 묶인 예약 현금·예약 주식이 해제된다 (order 메서드 기준)
  - [x] `MemberWithdrawalUseCase`가 주문 취소 → 현금 폐기 순서로 호출한다 (예약이 남아 있으면 현금 폐기가 거절되므로 순서가 바뀌면 안 된다)
  - [x] 탈퇴하면 진행 중 리그의 예약 현금·예약 주식이 0, 예수금이 0, 보유 수량은 그대로다 (`MemberWithdrawalUseCaseTest`, 순서를 바꾸면 폐기가 거절되는 것은 `OpenOrderClosingServiceTest#cashDiscardSucceedsAfterWithdrawalCancel`)
  - 테스트: `./gradlew test --tests "kr.ject.naspi.order.application.OpenOrderClosing*" --tests "kr.ject.naspi.order.application.MemberWithdrawalOrderConcurrencyTest" --tests "kr.ject.naspi.league.application.LeagueTradingServiceTest" --tests "kr.ject.naspi.member.application.MemberWithdrawalUseCaseTest" --tests "kr.ject.naspi.league.application.MemberWithdrawalLeagueTest" --tests "kr.ject.naspi.league.application.MemberWithdrawalStartConcurrencyTest"`
- 진행: order 메서드 `OpenOrderClosingService#cancelAllOfMember`(리그별 `LeagueTradingService#lockForClosing` → 플레이어 열린 주문 `MEMBER_WITHDRAWN` 취소·잔여 예약 해제, `MANDATORY`) 완료. `MemberWithdrawalUseCase`가 주문 취소 → `AssetWithdrawalService#discardCashOfMember` 순서로 호출하도록 연결했다 (ND-44).
- 결정: 탈퇴 경로는 리그 락을 직접 잡는다. `cancelAllOfMember`가 참여 중인(`STARTED`) 리그마다 leagueId 오름차순으로 `lockForClosing`(거래 가능 판정 없이 리그 락만, 종료 시각이 지난 리그도 처리)을 호출한 뒤 주문을 읽고, 주문 행 락·`FOR UPDATE` 일괄 조회는 쓰지 않는다. 리그 락은 탈퇴 트랜잭션 커밋까지 유지되어 현금 폐기 전에 새 주문이 끼어들지 못한다. `LimitOrderService#cancelOrder`의 주문 행 락은 중복 방어로 유지하는 것으로 ND-43에서 확정했다. 취소 대상은 열린 상태의 모든 유형, 실시간 발행은 하지 않는다. 탈퇴 UseCase는 대기실 퇴장을 주문 취소·현금 폐기보다 먼저 한다. 퇴장이 대기실 락을 잡으며 동시에 진행 중인 리그 시작의 커밋을 기다리므로, 이후 진행 중 리그 조회가 방금 시작된 리그를 빠뜨리지 않는다 (먼저 조회하면 탈퇴 일시만 기록되고 현금이 폐기되지 않는다, #76 리뷰).

### ORD-12 참여자는 종목의 호가창을 조회할 수 있다
- Jira: ND-45
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결)
- 선행: ORD-01
- 내용: 종목 상세·주문 화면의 호가창 조회 REST API. WebSocket 호가 토픽(`OrderBookTopic`)도 같은 조회 서비스를 재사용한다
- 완료 조건
  - [x] 진행 중인 리그의 참여자만 리그 내 종목의 호가를 조회할 수 있어야 한다. 비참여자, 대기실, 종료된 리그는 거절한다
  - [x] 대기 중인 지정가 주문의 미체결 잔여 수량을 가격별로 합산해 제공한다 (주문자 구분 없음)
  - [x] 매도 호가는 낮은 가격 순, 매수 호가는 높은 가격 순으로 각각 최대 5단계 제공하고, 주문이 없는 쪽은 빈 목록으로 제공한다
  - [x] 응답에 종목의 현재가를 포함한다
- 결정: v1 정책서에 호가 노출 정책이 없어 5단계로 임시 확정했다. 화면설계 확인 후 단계 수를 바꿀 수 있다
- 비고: 지정가 자전거래 잔량이 대기하면(ORD-04) 같은 참여자의 매수가가 매도가 이상인 교차 호가가 호가창에 보일 수 있다 (주문자 구분 없이 가격별 합산)

### ORD-13 참여자는 자신의 대기 주문과 완료된 주문 목록을 조회할 수 있다
- Jira: ND-97
- 선행: ORD-08
- 정책: [order.md#주문-내역-조회](../../policies/v1/domain/order.md#주문-내역-조회)
- 내용: 진행 중인 리그에서 본인이 접수한 주문의 대기/완료 목록. 내 자산 화면(AST-02)의 대기 중인 주문 목록도 이 API로 제공한다. 주문 한 건의 상세는 ORD-08
- 완료 조건
  - [x] 진행 중인 리그에서 본인이 접수한 주문만, 전체 종목 또는 특정 종목 기준으로 조회할 수 있어야 한다. 타인의 주문, 대기실, 종료된 리그는 거절한다
  - [x] 주문 1건 기준으로 체결·대기·취소 수량을 상태별로 합산한다. 거래일 변경으로 만료된 잔여 수량은 취소 수량에 합산한다
  - [x] 미체결 잔여 수량이 있는 주문(매수·매도 모두)은 대기 주문에 포함하고, 종목 이름, 수량, 매수/매도 구분, 1주당 주문 가격이 보여야 한다
  - [x] 일부 체결 후 잔여 수량이 대기 중인 주문은 대기 주문과 완료된 주문 목록에 모두 포함한다
  - [x] 완료된 주문 = 접수된 주문 중 수량의 일부 또는 전체가 체결·취소된 주문 (전량 대기 중이면 제외)
  - [x] 체결 단가가 한 가지면 주당 체결 단가, 둘 이상이면 평균 체결 단가(총 체결 금액 ÷ 총 체결 수량), 체결 수량 0주면 체결 단가 미제공
