# [리그] league

> 정책: [docs/policies/v1/league.md](../../policies/v1/domain/league.md)

## 대기실

### LEA-01 회원은 리그 이름을 정하고 자신의 종목을 상장해 리그를 만들 수 있다
- Jira: ND-50
- 정책: [league.md#리그-생성-및-초대](../../policies/v1/domain/league.md#리그-생성-및-초대)
- 선행: MBR-01
- 내용: 리그 이름과 방장의 종목(이름·소개)을 한 번에 받아 리그 생성. `LeagueCreationUseCase`가 리그·방장을 만들고 market에 방장 종목 상장(MKT-01)을 요청해 같은 트랜잭션에서 생성 완료. 생성 시 대기실과 초대 코드 발급
- 완료 조건
  - [x] 리그 이름 최대 12자, 모든 문자 허용, 중복 허용
  - [x] 리그당 공통 초대 코드 1개 생성 (영문 대문자·숫자 7자리, 대기실 리그 사이 중복 불가)
  - [x] 동시 참여 리그 수 제한 검증 (LEA-02)
- 메모: 리그 이름이나 방장 종목이 규칙에 맞지 않으면 리그 생성도 롤백

### LEA-02 회원은 대기실과 진행 중인 리그를 합쳐 최대 5개까지만 참여할 수 있다
- Jira: ND-51
- 정책: [league.md#리그-생성-및-초대](../../policies/v1/domain/league.md#리그-생성-및-초대)
- 선행: LEA-01, LEA-03
- 내용: 리그 생성(LEA-01)과 초대 코드 입장(LEA-03) 시 회원이 참여 중인 리그 수를 확인해 5개 이상이면 거절
- 완료 조건
  - [X] 대기실 + 진행 중 리그 합계 최대 5개, 종료된 리그는 제외
  - [X] 리그 생성 시와 대기실 입장 시 모두 검증
  - [X] 최대 참여 개수 초과 시 리그 생성·입장 불가 (오류 코드 205)
- 메모: 같은 회원이 동시에 여러 리그를 생성·입장하는 경우는 막지 않는다 (회원 단위 잠금 필요)

### LEA-03 회원은 초대 코드로 리그 대기실에 입장할 수 있다
- Jira: ND-50
- 정책: [league.md#대기실](../../policies/v1/domain/league.md#대기실)
- 선행: LEA-01
- 완료 조건
  - [x] 입장 시 대기자 상태
  - [x] 만료된 코드, 시작된 리그, 참여 제한 초과 시 거절
  - [x] 초대 코드는 대소문자 구분 없이 입력

### LEA-04 대기실의 사용자는 방장·참여자·대기자 목록과 리그 시작 가능 여부를 볼 수 있다
- Jira: ND-53
- 선행: LEA-03
- 완료 조건
  - [x] 방장, 참여자, 대기자 목록과 각 참여자의 종목 정보
  - [x] 리그 시작 가능 여부 (참여자 3명 이상, 대기자 0명)
- 비고: 다른 사용자의 상장 완료를 실시간으로 반영하는 정책("대기실 실시간 반영")은 웹소켓 리그 상세 토픽 [WS-07](../tasks/websocket.md#ws-07-리그-상세-토픽-추가-대기실-상장-완료-반영)에서 다룬다.

### LEA-05 대기자는 종목 상장을 마치면 참여자가 된다
- Jira: ND-53
- 정책: [league.md#대기실](../../policies/v1/domain/league.md#대기실)
- 선행: LEA-03, MKT-01
- 완료 조건
  - [x] 대기실에 진입한 사용자는 상장 완료 여부에 따라 대기자 또는 참여자로 구분 (방장도 상장을 완료하면 참여자)
  - [x] 상장 완료 시 대기자 → 참여자 전환, 상장 완료 여부·상장일시 기록 (방장 위임 기준)
  - [ ] 참여자 + 대기자 10명이면 입장 불가 (동시 입장 시에도 10명 초과 불가)

### LEA-06 대기실의 사용자는 리그 시작 전에 대기실을 나갈 수 있고, 방장이 나가면 다음 참여자에게 방장이 위임된다
- Jira: ND-80, ND-55
- 정책: [league.md#대기실](../../policies/v1/domain/league.md#대기실)
- 선행: LEA-05
- 완료 조건
  - [x] 참여자·대기자 퇴장 가능, 퇴장한 참여자의 종목 처리
  - [X] 방장 퇴장 시 상장 완료 순서상 다음 참여자에게 위임
  - [X] 다음 참여자가 없으면 대기실 삭제
- 결정: 퇴장한 참여자의 종목은 삭제한다. 나간 플레이어 행도 삭제해 초대 코드로 다시 입장할 수 있다. 삭제된 대기실은 `DELETED` 상태로 남기고 초대 코드를 폐기한다.
- 비고: 퇴장은 구현됨. 종목 삭제는 market에 종목 삭제 서비스가 생기면 `LeagueLeaveUseCase`의 TODO에서 호출한다.

### LEA-07 방장은 리그 시작 전에 리그 이름 수정, 리그 삭제, 참여자 추방을 할 수 있다
- Jira: ND-54
- 정책: [league.md#대기실](../../policies/v1/domain/league.md#대기실)
- 선행: LEA-05
- 완료 조건
  - [X] 리그 이름 수정, 리그 삭제, 참여자 추방은 방장만, 대기실 상태에서만 가능
- 결정: 방장은 참여자뿐 아니라 대기자(상장 전)도 추방할 수 있다. 방장 자신은 추방할 수 없다 (방장은 대기실 나가기로 위임). 추방된 플레이어는 나가기와 같이 행을 지우므로 초대 코드로 다시 입장할 수 있다. 삭제된 리그는 `DELETED` 상태로 남기고 초대 코드를 폐기한다.
- 비고: 추방된 참여자의 종목 삭제는 LEA-06과 같이 market에 종목 삭제 서비스가 생기면 `LeagueHostUseCase`의 TODO에서 호출한다.

### LEA-08 생성 후 7일 안에 시작되지 않은 대기실은 초대 코드와 함께 만료된다
- Jira: ND-51, ND-52, ND-107
- 정책: [league.md#리그-생성-및-초대](../../policies/v1/domain/league.md#리그-생성-및-초대)
- 선행: LEA-01, GLB-03
- 완료 조건
  - [X] 대기실 생성 후 7일 내 미시작 시 대기실과 초대 코드 만료
  - [X] 만료된 리그는 동시 참여 수에서 제외
  - [X] 만료 시 초대 코드 폐기, 폐기된 코드는 다른 리그에 재발급 가능
- 결정: 정책서(1.5)대로 생성 후 7일이 지난 대기실은 매일 09:00 KST 만료 스케줄러가 만료 처리하며(최대 +8일 유지), 만료 처리 전까지는 입장·상장·시작 등 대기실 기능을 모두 쓸 수 있다(ND-107). 만료 여부는 저장된 상태(`EXPIRED`)로만 판정하고 동시 참여 수도 저장 상태 기준으로 센다.
- 비고: 이중화 환경 동시 실행 처리는 `LeagueExpirationScheduler`의 TODO로 남겼다.

## 진행

### LEA-09 방장은 참여자가 3명 이상이고 대기자가 없을 때 리그를 시작할 수 있다
- Jira: ND-56, ND-57, ND-137
- 정책: [league.md#리그-시작-및-운영](../../policies/v1/domain/league.md#리그-시작-및-운영)
- 선행: LEA-05
- 내용: 시작 조건 검증 후 참여자 명단 고정, 같은 트랜잭션에서 자산 배분(AST-01) 직접 호출 → 완료 시 거래 개시
- 완료 조건
  - [X] 방장만 시작 가능, 참여자 3명 이상, 대기자 0명
  - [X] 자산 배분 완료 전에는 거래 불가 상태
  - [X] 시작 이후 리그 퇴장 불가
  - [X] 리그 시작 시 초대 코드 폐기
  - [x] 리그 시작 시 리그별 유동성 봇 1개 생성 (대기실·참여 인원·상장 대상에서 제외), 초기 자산 배분에 포함
  - [x] 봇 초기 주문(BOT-01)의 접수와 현금·주식 예약이 끝난 뒤 거래 개시
- 비고: 퇴장 불가는 대기실 퇴장(LEA-06) 구현 시 시작된 리그면 거절하도록 함께 처리한다.

### LEA-10 참여자는 리그 종료 시각과 현재 몇 거래일차인지 알 수 있다
- Jira: ND-58
- 정책: [league.md#리그-시작-및-운영](../../policies/v1/domain/league.md#리그-시작-및-운영), [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: GLB-03
- 완료 조건
  - [X] 종료 시각 = 시작 KST 날짜 + 7일, 09:00 KST
  - [X] 00:00~09:00 시작 시 당일 09:00까지는 거래일 계산에서 제외, 사용자에게는 1일차로 표시
  - [X] 특정 시각의 거래일 번호 계산 (09:00 이상 ~ 다음 날 09:00 미만)
  - [X] 경계 시각(08:59:59, 09:00:00) 테스트
- 결정: 새벽(00:00~09:00) 시작 구간은 별도 거래일이 아니라 1일차에 포함한다. 따라서 거래일은 언제 시작하든 1~7일차다 (정책서 "8거래일" → "7거래일", ERD `trading_day.일차` 1~8 → 1~7). 종료 시각은 리그 시작 시 `league.ends_at`에 확정하고, 1~7일차 `trading_day` 행도 시작 시 한 번에 만든다.
- 비고: 계산은 `TradingSchedule`(`League.tradingSchedule()`)이 맡는다. 현재 거래일차와 종료 시각은 리그 상세 조회(`GET /api/leagues/{leagueId}/detail`)의 `tradingDay`로 내려주며 대기실이면 `null`이다. 리그 시작 응답에도 `endsAt`을 포함한다. 종료 시각 이후 접근 차단은 LEA-12에서 처리하며, 그 전까지는 7일차로 응답한다.

### LEA-11 진행 중인 리그는 매일 09:00 KST에 다음 거래일로 전환된다
- Jira: ND-84
- 정책: [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: LEA-10
- 내용: 매일 09:00 KST에 진행 중인 리그마다 `TradingDayChangeUseCase`가 리그 락 안에서 전환을 처리하고, 같은 트랜잭션에서 market(MKT-06)·order(ORD-09) application을 직접 호출한다
- 결정: 거래일 N+1로 전환할 때 거래일 N을 마감하고 `trading_day.closed_at`에 기록한다. 기동 직후와 매일 09:00에 놓친 전환을 일차 순서대로 보정한다. 전환은 2~7일차 시작 6회이며, 종료 시각의 7일차 종가 확정은 LEA-12가 맡는다. 00:00~09:00에 시작한 리그는 당일 09:00에 전환이 없다. 09:00 이후 전환 처리 전에는 주문 접수를 거절한다(`LeagueTradingService#requireTradingDayOpened`, `213`, MKT-06)
- 완료 조건
  - [x] 후속 호출: MKT-06(종가 확정·기준가 적용), ORD-09(미체결 만료) — 각 스토리에서 `TradingDayChangeUseCase`에 연결. MKT-06 연결 완료(ND-99), ORD-09 연결 완료(ND-42)
  - 비고: 만료 중 오류로 전환이 롤백되면 그 리그는 다음 날 09:00 또는 재기동 때까지 재시도되지 않고 그동안 주문 접수가 `213`으로 거절된다. 현행 유지(로그 경보 후 수동 조치), 재시도 주기 단축은 별도 Task 후보([ORD-09](order.md#ord-09-지정가-주문의-미체결-잔량은-다음-거래일-0900에-자동으로-만료된다) 위험 참고)
  - [x] 서버 재시작·중복 실행 시에도 한 번만 처리 — `./gradlew test --tests "kr.ject.naspi.league.application.TradingDayChange*"`
  - [x] 후속 호출: BOT-05(봇 거래일 전환 주문 접수·예약, 새 거래일 거래 개시 전)

### LEA-12 리그는 종료 시각에 자동으로 종료되고, 이후에는 결과 페이지만 열린다
- Jira: ND-85, ND-142
- 정책: [league.md#리그-시작-및-운영](../../policies/v1/domain/league.md#리그-시작-및-운영)
- 선행: LEA-10
- 내용: 종료 시각 이후 최대 1분 안에 상태 기준으로 종료한다. 매분 0초(KST)와 기동 직후 `LeagueEndScheduler`가 ① 종료 시각이 지난 진행 중 리그를 `LeagueEndUseCase#end`(리그 락, 별도 트랜잭션)로 `ENDED` 전환·초대 코드 폐기하고 커밋한 뒤 `LeagueEnded`를 한 번 발행, ② `ENDED`이면서 결과 스냅샷이 없는 리그를 `LeagueEndAggregationUseCase#aggregate`(리그 락, 한 트랜잭션)로 집계한다. 집계 흐름: 밀린 거래일 전환 보정(`TradingDayChangeUseCase#catchUpAfterEnd`, 1~6일차) → 7일차 마감(market `StockTradingDayService#closeLastTradingDay` 종가 확정, `TradingDay#closeLast`) → ORD-10 미체결 지정가 전체 취소(`OpenOrderClosingService#cancelAllOfLeague`, 취소 시각 = 집계 시각) → LEA-13 결과 산정(`LeagueResultUseCase#calculate`)
- 결정: 스케줄러는 매분 0초(KST) cron + 기동 시 보정을 둔다 (ND-87에서 09:00 cron을 대체). 집계에 실패한 리그는 롤백되어 `ENDED`로 남고 다음 분 또는 재기동 때 다시 집계되어 결과 집계 중(215) 상태가 길게 이어지지 않는다. 종료 처리 시각 컬럼(`league.ended_at`)은 두지 않는다(7일차 `trading_day.closed_at`에 남는다). `LeagueEnded(leagueId, endedAt)`는 websocket 전용으로 발행만 하고 구독은 WS-04에서 한다. 발행은 `ENDED` 전환 커밋 직후 `LeagueEndScheduler`가 트랜잭션 밖에서 하며(ND-142), 발행 실패는 예외를 잡아 집계를 막지 않는다. 전환은 한 번만 일어나므로 발행도 한 번이다
- 결정(ND-142): 종료를 시각이 아닌 상태 기준으로 바꿨다. `LeagueEndUseCase#end`가 별도 트랜잭션에서 `ENDED` 전환·초대 코드 폐기를 먼저 커밋하고, 커밋 뒤 스케줄러가 `LeagueEnded`를 한 번 발행한다(발행 유실은 수용, 클라이언트는 212로 확인). 집계는 `LeagueEndAggregationUseCase#aggregate`가 `ENDED`이면서 결과 스냅샷(`league_result`)이 없는 리그를 매분 재처리한다(집계 완료 알림 없음, 완료 컬럼 없음). 전환 전 최대 1분은 STARTED라 거래·주문이 유효하며 미체결 취소 시각은 집계 시각이다. 집계 재시도는 횟수 제한·실패 알림 없이 에러 로그로만 확인한다(영구 실패는 집계 로직 오류·데이터 훼손일 때만 가능, 필요 시 지표·알림 후속). 종료 후 차단·결과 조회는 시각이 아닌 `ENDED` 상태와 스냅샷 유무(215)로 판정한다. 종료 유예 구간(종료 시각~전환)에 탈퇴한 회원의 자산 처리는 봇 담당자와 협의한다
- 결정: 종료 후 차단은 `LeagueQueryService#requireAccessiblePlayer`(입장 확인 `004` → 리그 상태 `212`, 상태 기준: `ENDED`이면 `212`, ND-142)를 각 모듈 application에서 호출한다. 대상: 내 자산, 종목 목록·상세, 종목 소개 수정, 공시 목록·상세·삭제, 뉴스 목록·상세·재생성, 댓글 목록·삭제, 공시 반응, 피드, websocket 내 자산 토픽 구독(`findAccessiblePlayerId`), 리그 상세(`GET /api/leagues/{leagueId}/detail`). 공시·댓글·반응 작성은 `findCurrentTradingDay`가 `ENDED`부터 빈 값을 돌려 막는다. `GET /api/leagues/{leagueId}/detail`은 결과 페이지(LEA-14) 전까지 종료 리그의 이름·참여자 표시용으로 열어 둔다 → LEA-14에서 닫음. 나머지 websocket Authorizer(종목·호가·캔들·알림)는 WS-01~05에서 리그 참여자 확인을 넣을 때 같은 메서드를 쓴다
- 진행: 결과 산정(LEA-13·MKT-07·INT-05) 호출은 LEA-13(ND-86)에서 ③ 뒤 ⑦ 앞, 같은 트랜잭션에 연결했다 (`LeagueEndUseCase` Javadoc에 위치 기재)
- 완료 조건
  - [x] 리그 종료 UseCase가 ORD-10(미체결 전체 취소) → LEA-13(결과 산정)을 직접 호출. 종료 시각의 7일차 종가 확정 포함 — ORD-10 연결·7일차 종가 확정 완료(ND-85), LEA-13 연결 완료(ND-86) — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueEnd*"`
  - [x] 종료 후 결과 페이지 외 리그 API 접근 차단 — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueQueryServiceTest"` 외 각 모듈 `endedLeagueBlocked`
  - [x] 종료 시 초대 코드 폐기 — `./gradlew test --tests "kr.ject.naspi.league.domain.LeagueTest"`
  - [x] 서버 재시작·중복 실행·거래일 전환과 동시 실행에도 한 번만 처리 — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueEnd*"`

## 결과

### LEA-13 리그가 종료되면 참여자의 최종 총자산과 순위가 산정된다
- Jira: ND-86, ND-138
- 정책: [league.md#리그-결과](../../policies/v1/domain/league.md#리그-결과)
- 선행: LEA-12, MKT-07, AST-05
- 완료 조건
  - [x] 최종 총자산 = 최종 현금 + Σ(보유 수량 × 종료 평가 가격), 원 미만 절사 — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [x] 자사주 포함, 총자산 동일 시 공동 순위 — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [x] 공동 순위 이후의 순위는 해당 순위에 동점자 수를 더해 산정 (예: 공동 1위 2명이면 다음은 3위) — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [x] 최종 손익 = 최종 총자산 - 1억 원, 최종 수익률 = 최종 손익 ÷ 1억 원 × 100 — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [x] 종료 전 탈퇴자는 순위·결과에서 제외 — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [x] 결과 스냅샷 저장 (참여자별 현금, 종목별 보유 수량·평가액, 총자산) — `./gradlew test --tests "kr.ject.naspi.league.*Result*" --tests "kr.ject.naspi.league.domain.RankingTest"`
  - [ ] 유동성 봇은 최종 순위 산정에서 제외
- 비고: 공동 순위·후속 순위 계산은 LEA-19 일일 랭킹과 같은 로직을 공유한다 (`league/domain/Ranking`)
- 결정: 최종 수익률은 자산 조회와 같이 소수점 둘째 자리에서 반올림해 첫째 자리까지 표시하고, 음수는 절댓값 기준으로 반올림한다
- 결정: 공동 순위인 참여자는 상장 일시(`player.listed_at`)가 이른 참여자를 먼저 나열하고, 상장 일시가 같으면 플레이어 ID 순으로 나열한다 (정책서 2.5, 2.6 일일 랭킹도 같은 기준). `Ranking#rank`의 동점 나열 순서로 전달한다
- 결정: 손익·수익률은 asset 총자산 집계(`PlayerTotalAsset#totalProfit`·`totalReturnRate`, 자산 조회 4.4와 같은 기준)가 계산한 값을 `league_result_player.final_profit`·`final_return_rate`(scale 1)에 저장한다. 결과 자식 테이블(`league_result_stock`·`league_result_player`·`league_result_holding`)에도 `league_id`를 둔다
- 결정: `league_result_player.display_name`에는 종료 시점 회원 이름을 저장한다. 종료 후 탈퇴해도 행을 고치지 않고 결과 조회(LEA-14, ND-87)에서 '탈퇴한 사용자'로 표시한다. 종료 시각 이후·종료 처리 전에 탈퇴해 회원 정보가 이미 삭제된 경우에만 '탈퇴한 사용자'로 저장한다
- 결정: `league_result.finalized_at`은 종료 처리 실행 시각이다. 결과 대상 참여자가 0명(전원 종료 전 탈퇴)이면 `league_result`·종목 평가만 저장하고 정상 종료한다

### LEA-14 참여자는 종료된 리그의 최종 순위와 참여자별 자산 내역을 영구히 조회할 수 있다
- Jira: ND-87, ND-138
- 정책: [league.md#리그-결과](../../policies/v1/domain/league.md#리그-결과)
- 선행: LEA-13, LEA-18
- 완료 조건
  - [x] 최종 순위와 참여자별 세부 내역 공개 — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueResultQueryUseCaseTest" --tests "kr.ject.naspi.league.api.result.LeagueResultControllerTest"`
  - [x] 본인의 거래일별 현금·보유 주식 평가금액·총자산 추이 공개 (LEA-18 집계 사용, 탈퇴자 행은 조회 시 제외) — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueResultQueryUseCaseTest" --tests "kr.ject.naspi.league.infra.DailyAssetSnapshotJpaRepositoryTest"`
  - [x] 영구 보관 — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueResultQueryUseCaseTest"`
  - [ ] 유동성 봇은 최종 순위와 참여자별 결과 공개에서 제외
- 결정: 결과 API `GET /api/leagues/{leagueId}/result`는 `League#requireResultReady`로 판정한다. ENDED면 결과, 종료 시각 이후 종료 처리 전이면 `215`(`LEAGUE_RESULT_CALCULATING`), 종료 시각 전(대기실 포함)이면 `214`(`LEAGUE_NOT_ENDED`), 만료·삭제 대기실은 `204`. 모두 기존 관례대로 HTTP 200 + `code`
- 결정: 조회 권한은 리그 참여자(플레이어 행이 있는 회원)만이다. 입장 확인(`004`)을 먼저 하고 리그 상태 판정은 그 뒤에 해 입장하지 않은 회원에게 리그 상태를 알리지 않는다 (없는 리그도 `004`)
- 결정: 리그 상세 `GET /api/leagues/{leagueId}/detail`은 `ENDED`부터 `212`로 닫는다 (`LeagueQueryService#getPlayers`에 `requireOngoing`, 에러 순서 `204` → `004` → `212`)
- 결정: 응답 필드에 최종 손익·수익률(`final_profit`·`final_return_rate` 저장값), 참여자별 상장 종목(stockId, 이름), 리그 종목별 종료 평가 가격(리그 단위 `stocks` 목록에 한 번만), 리그 `startedAt`·`endsAt`을 넣는다. 보유 행의 자사주 여부(상장 종목 stockId 비교로 프론트가 판단), `finalizedAt`, 거래일별 수익률, 종료 전 탈퇴 인원은 넣지 않는다
- 결정: 집계 실패 시 215가 길게 이어지지 않도록 리그 종료 스케줄러를 매분 재처리로 바꿨다(LEA-12 결정 참고). 종료 알림(`LeagueEnded` → websocket `LEAGUE_ENDED`)은 `ENDED` 전환 커밋 직후 한 번 발행되며(ND-142, 집계 완료 알림은 없다), 프론트는 알림이나 212를 받으면 결과 API를 215가 끝날 때까지 다시 조회한다
- 결정: 정렬은 저장 순서에 기대지 않고 최종 순위 → 상장 일시 → 플레이어 ID 순이다. 거래일별 추이는 조회자 본인 행만 읽으므로(조회자는 로그인한 회원이라 탈퇴자일 수 없다) 탈퇴자 행을 따로 거르지 않는다

### LEA-15 탈퇴한 회원은 리그 종료 전이면 결과에서 제외되고, 종료 후면 '탈퇴한 사용자'로 표시된다
- Jira: ND-88
- 정책: [member.md#회원-탈퇴](../../policies/v1/domain/member.md#회원-탈퇴)
- 선행: MBR-06, LEA-13
- 완료 조건
  - [x] 종료 전 탈퇴: 결과 산정·보관 대상에서 제외 — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueResultUseCaseTest"`
  - [x] 종료 후 탈퇴: 확정 결과 유지, 표시 이름 '탈퇴한 사용자' — `./gradlew test --tests "kr.ject.naspi.league.application.LeagueResultQueryUseCaseTest"`
  - [x] 대기실 상태에서 탈퇴: 대기실 퇴장 처리와 상장한 종목 폐기, 방장이면 방장 위임과 동일하게 처리
  - [x] 시작된 리그의 플레이어에 탈퇴 일시 기록, 종료 시각 전 탈퇴인지 판정 가능
  - [x] 진행 중인 리그 화면(참여자 목록 등)에서 탈퇴한 참여자의 표시 이름은 '탈퇴한 사용자'
- 결정: 시작된 리그의 플레이어 행은 지우지 않고 `player.withdrawn_at`(탈퇴 일시)을 기록한다. `member_id`는 그대로 둔다. 결과 제외·결과 화면 표시(앞의 두 조건)는 결과 산정(LEA-13, ND-86)·결과 조회(LEA-14, ND-87)에서 이 기록을 쓴다. 대기실 탈퇴는 LEA-17(ND-83)에서 처리됐다.
- 진행: 종료 전 탈퇴자 제외는 LEA-13(ND-86)에서 `Player#isWithdrawnBefore`로 처리했다
- 진행: 종료 후 탈퇴자 표시는 LEA-14(ND-87) 결과 조회에서 `player.withdrawn_at`으로 처리 (`league_result_player.display_name` 행은 고치지 않음)

### LEA-16 회원은 자신이 참여한 대기실·진행 중·종료 리그 목록을 볼 수 있다
- Jira: ND-89
- 선행: LEA-01
- 내용: 대기실·진행 중·종료 리그 목록 (정책서에 명시되지 않았으나 화면에 필요)
- 결정: 노출 정보는 league 모듈 정보만(Service로 구현), 응답은 `status` 필드가 있는 배열 하나이며 상태와 관계없이 내 입장 일시(`joinedAt`) 최신순(같으면 리그 ID 내림차순)으로 정렬한다
- 결정: 상장 전 대기자가 입장한 대기실도 포함하고 `listed=false`로 구분한다. 나가거나 추방된 리그와 탈퇴한 회원의 리그는 나오지 않는다
- 결정: 페이지네이션 없이 전체를 반환한다. API는 `GET /api/leagues/me`
- 결정: 상태는 저장된 상태를 그대로 응답하며(시각 기반 상태 판정 없음), 목록 대상은 저장 상태가 WAITING, STARTED, ENDED인 리그다. DELETED와 EXPIRED는 제외한다. 생성 후 7일이 지났어도 만료 처리 전인 대기실은 대기실(WAITING)로 나온다
- 결정: 각 항목에 내 최종 순위(`rank`)를 담는다. 종료(ENDED) 리그이고 결과 집계(LEA-13 `league_result_player`)가 끝난 경우에만 값이 있고, 그 외에는 `null`이다

### LEA-17 대기실에서 회원이 탈퇴하면 대기실에서 퇴장되고 상장한 종목은 폐기되며, 방장이면 방장이 위임된다
- Jira: ND-83
- 정책: [member.md#회원-탈퇴](../../policies/v1/domain/member.md#회원-탈퇴)
- 선행: MBR-06, LEA-06
- 완료 조건
  - [x] 탈퇴 시 소속 대기실에서 퇴장 처리
  - [x] 대기실에서 상장한 종목 폐기
  - [x] 탈퇴자가 방장이면 LEA-06의 방장 위임과 동일하게 처리

### LEA-18 시스템은 거래일이 끝날 때마다 참여자별 총자산을 종가 기준으로 집계한다
- Jira: ND-90
- 정책: [league.md#리그-결과](../../policies/v1/domain/league.md#리그-결과)
- 선행: LEA-11, MKT-06, AST-08
- 완료 조건
  - [x] 각 거래일 종료 시점의 전체 현금과 종목별 보유 수량 기준으로 집계
  - [x] 보유 주식은 해당 거래일 종가로 평가, 총자산 = 전체 현금 + 보유 주식 평가 금액
  - [x] 마지막 거래일에는 최종 총자산 산출 (LEA-13), LEA-13 결과를 7일차 집계로 저장
- 결정: 집계 결과는 일일 랭킹(LEA-19)과 최종 결과(LEA-13)에서 쓴다. 참여자별 총자산은 반드시 저장한다 (ERD `daily_asset_snapshot`)
- 결정: 종목별 보유는 저장하지 않고 참여자별 현금·보유 주식 평가금액·총자산을 저장한다. 7일차는 LEA-13 최종 결과(종료 평가 가격)로 저장한다. 탈퇴자도 저장하고 조회할 때 거른다

### LEA-19 참여자는 직전 거래일 기준 일일 랭킹을 조회할 수 있다
- Jira: ND-114, ND-138
- 정책: [league.md#일일-랭킹](../../policies/v1/domain/league.md#일일-랭킹)
- 선행: LEA-18, LEA-11
- 완료 조건
  - [x] 직전 거래일 종료 시점의 총자산(LEA-18 거래일별 자산 집계)이 높은 순서로 순위 산정
  - [x] 총자산 동일 시 공동 순위, 이후 순위는 해당 순위에 동점자 수를 더해 산정 (예: 공동 1위 2명이면 다음은 3위)
  - [x] 수익률 = (총자산 - 1억 원) ÷ 1억 원 × 100, 소수점 둘째 자리에서 반올림 (음수는 절댓값 기준)
  - [x] 대기실·1일차에는 공개하지 않고 2일차 09:00 KST에 첫 공개
  - [x] 매 거래일 09:00 KST에 직전 거래일 집계 결과로 갱신
  - [x] 09:00 이후 새 집계가 끝나기 전까지는 이전 순위를 유지하고, 집계가 끝나면 갱신 (이전 순위가 없으면 미공개)
  - [ ] 기준 거래일 종료 시각(다음 거래일 09:00 KST) 전에 탈퇴한 참여자는 순위 산정에서 제외 (정책 변경으로 재확인 필요)
  - [ ] 기준 거래일 종료 시각 이후에 탈퇴한 참여자는 다음 갱신까지 기존 순위를 유지하고 표시 이름은 '탈퇴한 사용자' (정책 변경으로 재확인 필요)
  - [ ] 유동성 봇은 일일 랭킹 산정과 공개에서 제외
- 비고: 순위 계산은 LEA-13 최종 순위와 같은 로직을 쓴다 (`league/domain/Ranking`)
- 결정: API는 `GET /api/leagues/{leagueId}/daily-ranking`. 진행 중인 리그의 참여자만 조회한다 (미입장 `004`, `ENDED`부터 `212`)
- 결정: 공개 전(대기실·1일차)에는 성공 응답에 `published:false`와 빈 목록을 준다
- 결정: 09:00 이후 직전 거래일 마감 처리 전에는 그 전 거래일 집계로 응답한다(기준 거래일자로 구분). 그 전 거래일 집계도 없으면(2일차 09:00 직후) `published:false`. 기획 확인(2026-12-01): 다음 산정 결과가 나오기 전까지 이전 결과를 유지
- 결정: 순위는 저장하지 않고 조회할 때 거래일별 자산 집계(`daily_asset_snapshot`)로 계산한다 (ERD 변경 없음)
- 결정: 응답은 `published`, 기준 거래일 번호(`tradingDay`)와 날짜(`tradingDate`), 참여자별 순위·이름·상장 종목 이름·총자산·수익률·본인 여부다. 손익, 종목 색(`stockColor`), 현금·주식 평가금액 내역은 넣지 않는다 (화면 설계 `.claude/plans/img_1.png`)
