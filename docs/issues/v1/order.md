# [주문] order

> 정책: [docs/policies/v1/order.md](../../policies/v1/domain/order.md)

### ORD-01 시스템은 체결을 주문자 기준의 기록으로 관리한다
- Jira: ND-34
- 정책: [order.md#주문](../../policies/v1/domain/order.md#주문), [#체결](../../policies/v1/domain/order.md#체결)
- 내용: 주문이 전량 즉시 체결되므로 주문 1건 = 체결 1건이다. 별도 주문 테이블 없이 `trade`에 플레이어, 매매 구분, 종목, 거래일, 체결가, 수량, 금액, 일시를 기록한다
- 완료 조건
  - [x] 수량은 1주 단위 양의 정수
  - [x] `trade`가 주문자 한 명 기준으로 기록된다 (플레이어 ID, 매매 구분)
  - [x] `orders`와 주문 상태·주문 유형·호가창 모델을 제거한다
- 결정: `orders` 테이블은 삭제하고 `trade`만 저장한다 (ERD 반영 완료). 기존 `orders` 데이터는 옮기지 않고 버린다
- 진행: `trade` 모듈의 `Trade`가 `trade` 테이블에 저장한다. order 모듈은 삭제했다
- 결정: 매수자·매도자 기준인 기존 `trade` 행은 매수자 행과 매도자 행으로 나누고 요청 ID는 비워 둔다. 새 버전 배포 전에 [v1-remove-order.sql](../../db/v1-remove-order.sql)을 실행한다

### ORD-02 참여자는 수량만 입력해 현재가로 매수·매도할 수 있다
- Jira: ND-35, ND-73
- 정책: [order.md#주문](../../policies/v1/domain/order.md#주문)
- 선행: ORD-01, AST-03, AST-04, MKT-13
- 완료 조건
  - [x] 매수·매도 모두 수량만 받고 가격은 받지 않는다
  - [x] 거래 가능 상태(자산 배분 완료, 종료 전) 리그의 참여자만 주문할 수 있다
  - [x] 자산 부족으로 인한 거절은 보유 현금 부족과 보유 수량 부족뿐이다
  - [x] 체결 결과(체결가, 수량, 금액, 일시)를 요청의 응답으로 안내한다
  - [x] 같은 요청 ID(`requestId`)가 다시 오면 새로 체결하지 않고 처음 체결 결과를 응답한다 (동시에 온 경우 포함)
  - [x] 지정가·시장가 주문 API를 제거한다
- 결정: 중복 요청은 `trade`에 저장한 요청 ID로 막는다 (플레이어와 요청 ID에 유니크 제약)
- 진행: `POST /api/leagues/{leagueId}/trades` → `TradeService.trade` → `TradeExecutionService.execute`. 09:00 거래일 전환 전이면 전환을 끝낸 뒤 새 거래일로 체결한다. 테스트: `./gradlew test --tests "kr.ject.naspi.trade.*"`
- 결정 필요: 구현한 API의 경로와 요청·응답 형식 확인 (프론트 협의): [API 변경점](../../api/v1-news-price-changes.md#21-매수매도-제안)

### ORD-03 주문은 처리 시점의 현재가로 전량 즉시 체결된다
- Jira: ND-36, ND-74
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결)
- 선행: ORD-01, AST-05
- 내용: 체결 시 정산(AST-05)과 거래량 갱신(MKT-05) 후 `TradeCompleted` 이벤트 발행
- 완료 조건
  - [x] 상대 주문과 관계없이 전량 즉시 체결
  - [x] 체결가 = 서버가 주문을 처리하는 시점의 현재가
  - [x] 체결은 현재가를 바꾸지 않는다
  - [x] 체결 기록을 정산과 같은 트랜잭션에서 저장하고, 수정·삭제하지 않는다
  - [x] 가격·시간 우선 매칭과 부분 체결 로직을 제거한다
- 결정: 화면에 보이던 가격과 처리 시점의 현재가가 달라도 거절하지 않고 현재가로 체결한다. 차이는 프론트가 응답의 체결가·금액으로 표시한다
- 결정: 직렬화는 리그 행 DB 락으로 한다 (pod가 여러 개여도 동작해야 하므로 JVM 락 불가). 락 순서는 리그 락 → asset 락으로 고정한다

### ORD-04 ~~같은 참여자의 매수·매도 주문끼리는 체결되지 않는다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 상대 주문과 체결하지 않아 자전거래가 생기지 않는다. 기존 구현 제거 완료
- Jira: ND-37, ND-135
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결)
- 선행: ORD-03
- 완료 조건
  - [X] 신규 주문과 본인 대기 주문이 모두 지정가이면 본인 주문을 만난 시점에 추가 체결 탐색을 멈추고, 신규 미체결 잔량은 취소하지 않고 대기 (자산 예약 유지, 이후 다른 참여자의 신규 주문과 체결 가능)
  - [X] 신규 주문이 시장가이면 신규 주문의 미체결 잔량 취소
  - [X] 기존 대기 주문과 이미 체결된 부분 유지
- 진행: 본인 대기 주문을 만나면 탐색을 멈추고(`OrderMatcher`), 지정가는 잔량을 대기시키며 시장가만 잔량을 `SELF_TRADE_PREVENTED`와 취소 일시로 취소한다. 시장가가 자전거래로 멈추면 시장가 사유보다 우선한다.
- 비고: 정책 변경으로 지정가끼리는 잔량을 취소하지 않으므로 `SELF_TRADE_PREVENTED`는 시장가 주문에만 남는다

### ORD-05 ~~참여자는 수량만 지정해 최우선 호가 기준 5% 이내에서 즉시 체결되는 시장가 주문을 넣을 수 있다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 주문 방식이 현재가 주문 하나로 통합됐다 (ORD-02). 기존 구현 제거 완료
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

### ORD-06 주문과 주가 변동이 동시에 몰려도 체결가와 자산 정합성이 보장된다
- Jira: ND-39
- 정책: [order.md#체결](../../policies/v1/domain/order.md#체결), [asset.md#주문-가능-자산-및-정산](../../policies/v1/domain/asset.md#주문-가능-자산-및-정산)
- 선행: ORD-03, MKT-13
- 완료 조건
  - [x] 동시 주문으로 보유 현금·보유 수량을 초과해 체결되지 않는다 (동시성 테스트)
  - [x] 뉴스로 주가가 바뀌는 중에 들어온 주문은 변경 전 또는 변경 후 가격 중 확정된 하나로 체결된다
- 결정: 직렬화 방식은 리그 행 DB 락이다 (ORD-03 결정 참고)

### ORD-07 ~~참여자는 자신의 미체결 주문을 취소할 수 있다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 미체결 주문이 생기지 않아 취소할 주문이 없다. 기존 구현 제거 완료
- Jira: ND-40, ND-72
- 정책: order.md#미체결-주문-관리 (삭제된 정책)
- 선행: ORD-02, AST-06
- 완료 조건
  - [X] 본인 주문의 미체결 잔량만 취소, 예약 자산 해제
  - [X] 가격·수량 변경은 취소 후 신규 주문으로 처리 (새 접수 시각 기준)
- 진행: `POST /api/leagues/{leagueId}/orders/{orderId}/cancel`(`OrderCancelController`) → `LimitOrderService.cancelOrder`. 리그 락 → 주문 행 락(`findWithLockById`) → 취소 → 잔량 예약 해제 순서다. 없는 주문·다른 리그 주문·남의 주문은 모두 `ORDER_NOT_FOUND`(`504`)로 응답해 남의 주문 존재 여부를 알리지 않는다. 체결 완료·취소·만료된 주문은 `INVALID_ORDER_STATUS_TRANSITION`(`502`).
- 결정 (ND-72, PM 확인): 별도 주문 변경(정정) 기능은 두지 않는다. 사용자가 가격·수량을 바꾸려면 취소 API로 기존 주문을 취소한 뒤 지정가 주문 API로 새 주문을 넣는다. 새 주문은 새 접수 시각으로 시간 우선순위가 정해지므로 정책서 §5.6 "변경"과 같다.
- 진행 (취소 사유): 취소 시 사유 `USER_REQUESTED`와 취소 일시(리그 락 뒤 거래 가능 판정 시각) 기록.
- 비고 (asset 구현 시 전달받은 주의사항): asset은 플레이어별 예약 합계만 알므로 같은 주문의 예약을 두 번 해제하지 않도록, order가 주문 행 락으로 상태 전환을 한 번만 처리한다.

### ORD-08 참여자는 자신의 체결 1건을 상세 조회할 수 있다
- Jira: ND-41
- 선행: ORD-02
- 정책: [order.md#주문-내역-조회](../../policies/v1/domain/order.md#주문-내역-조회)
- 완료 조건
  - [ ] 진행 중인 리그에서 본인의 체결만 조회할 수 있다. 타인의 체결, 대기실, 종료된 리그는 거절한다 (정책 변경으로 재확인 필요)
  - [ ] 종목, 매수·매도 구분, 체결 일시, 체결 단가, 체결 수량을 제공한다 (정책 변경으로 재확인 필요)
  - [x] 주문 유형, 지정 가격, 취소·대기 내역을 응답에서 제거한다
- 진행: order 모듈을 삭제하면서 기존 상세 API(`GET /api/leagues/{leagueId}/orders/{orderId}`)도 없어졌다. 체결 1건 조회 API는 만들지 않았다
- 결정 필요: 제공 정보가 목록(ORD-13)과 같으므로 상세 API를 유지할지 여부. 제안(삭제): [API 변경점](../../api/v1-news-price-changes.md#23-상세-제안-삭제)

### ORD-09 ~~지정가 주문의 미체결 잔량은 다음 거래일 09:00에 자동으로 만료된다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 미체결 주문이 생기지 않아 만료가 없다. 기존 구현 제거 완료
- Jira: ND-42
- 정책: order.md#미체결-주문-관리 (삭제된 정책)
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

### ORD-10 ~~리그가 종료되면 주문 접수가 막히고 모든 미체결 주문이 취소된다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 미체결 주문이 생기지 않는다. 종료 후 주문 거절은 ORD-02에서 확인한다. 기존 취소 구현 제거 완료
- Jira: ND-43
- 정책: order.md#미체결-주문-관리 (삭제된 정책)
- 선행: LEA-12, AST-06
- 완료 조건
  - [x] 종료 시각 이후 주문 접수·체결 불가
  - [x] 모든 미체결 주문 취소 및 예약 자산 해제 (order 메서드 기준)
- 테스트: `./gradlew test --tests "kr.ject.naspi.order.application.OpenOrderClosing*" --tests "kr.ject.naspi.order.application.LeagueEndOrderConcurrencyTest"`
- 진행: order 메서드 `OpenOrderClosingService#cancelAllOfLeague(leagueId, endedAt)`(`lockForClosing` → 리그 지정가 열린 주문 `LEAGUE_ENDED` 취소·잔여 예약 해제, `MANDATORY`) 완료. LEA-12 리그 종료 UseCase(`LeagueEndUseCase`) 연결 완료(ND-85)
- 결정: 리그 락을 직접 잡고(`lockForClosing`) 주문 행 락은 쓰지 않는다. 취소 시각은 호출자가 넘기는 종료 시각이고, 종료 시각 전 호출은 막지 않는다(LEA-12 책임). 주문을 바꾸는 모든 경로가 리그 락 안에 있어 `LimitOrderService#cancelOrder`의 주문 행 락은 중복 방어로 유지하기로 확정했다. 호출자(LEA-12)는 밀린 거래일 전환을 먼저 끝낸 뒤 이 메서드를 호출하고, 남은 열린 지정가 주문은 거래일 구분 없이 모두 `LEAGUE_ENDED`로 취소한다.

### ORD-11 ~~회원이 탈퇴하면 참여 중인 모든 리그의 미체결 주문이 취소된다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 미체결 주문이 생기지 않는다. 탈퇴 시 자산 처리는 AST-07 참고. 기존 구현 제거 완료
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

### ORD-12 ~~참여자는 종목의 호가창을 조회할 수 있다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 호가창이 삭제됐다. 기존 구현 제거 완료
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

### ORD-13 참여자는 자신의 체결 내역을 조회할 수 있다
- Jira: ND-97
- 선행: ORD-02
- 정책: [order.md#주문-내역-조회](../../policies/v1/domain/order.md#주문-내역-조회)
- 완료 조건
  - [x] 진행 중인 리그에서 본인의 체결만, 전체 종목 또는 특정 종목 기준으로 조회할 수 있다. 대기실, 종료된 리그는 거절한다
  - [x] 종목, 매수·매도 구분, 체결 일시, 체결 단가, 체결 수량을 제공한다
  - [x] 대기 주문 목록과 상태별 수량 합산, 평균 체결 단가를 제거한다
- 진행: `GET /api/leagues/{leagueId}/trades` → `TradeHistoryService.findMine`
- 결정 필요: 구현한 API 경로와 필드 이름 확인 (프론트 협의): [API 변경점](../../api/v1-news-price-changes.md#22-체결-내역-제안)
