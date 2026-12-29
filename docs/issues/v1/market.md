# [시장] market

> 정책: [docs/policies/v1/market.md](../../policies/v1/domain/market.md)

### MKT-01 대기자는 자신의 종목 이름과 소개를 작성해 리그에 상장할 수 있다
- Jira: ND-60, ND-76
- 정책: [market.md#종목-상장](../../policies/v1/domain/market.md#종목-상장)
- 선행: LEA-03
- 내용: 대기실에서 종목 이름·소개 작성 후 저장, `StockListed` 이벤트 발행
- 완료 조건
  - [x] 리그당 1인 1종목, 이름·소개 필수
  - [x] 이름: 앞뒤 공백 제거 후 최대 12자, 모든 문자 허용 (특수문자만으로 구성 불가), 같은 리그 내 중복 불가
  - [x] 소개: 최대 50자
  - [x] 종목 이름에 이모지를 쓸 수 없다. 그림으로 표시되는 문자를 이모지로 보고, `★`, `♥`처럼 글자로 표시되는 특수문자는 허용한다
  - [x] 만료된 대기실(생성 후 7일 경과)에서는 상장 불가, 상장 요청 시점에 만료 여부를 다시 검증 (ND-76)
- 메모: 리그 상태(대기실 여부)·플레이어 ID·참여자 전환은 INT-08에서 league `application`과 연동했다

### MKT-02 참여자는 대기실에서 종목명을, 리그 시작 이후에도 종목 소개를 수정할 수 있다
- Jira: ND-61, ND-66
- 정책: [market.md#종목-상장](../../policies/v1/domain/market.md#종목-상장)
- 선행: MKT-01
- 완료 조건
  - [x] 본인 종목만 수정 가능
  - [x] 종목명은 대기실 상태에서만 수정 가능, 리그 시작 후 불가
  - [x] 종목 소개는 대기실과 리그 시작 이후 모두 수정 가능
  - [x] MKT-01과 동일한 검증
  - [x] 수정하는 종목 이름에 이모지를 쓸 수 없다
- 결정: 종료된(`ENDED`) 리그에서는 소개를 수정할 수 없다 (league.md "종료 상태부터 결과 페이지만 접근"). 오류 코드 `LEAGUE_ALREADY_ENDED`(212). 입장하지 않은 회원의 상장·수정은 `FORBIDDEN`(004)

### MKT-03 ~~시스템은 기준가 대비 ±30%와 100원 호가 단위로 상·하한가를 계산한다~~
- 상태: **폐기** (정책 변경, 2026-12-27). 가격제한폭이 삭제됐다. 기존 구현 제거 완료
- Jira: ND-75
- 정책: market.md#가격제한폭 (삭제된 정책)
- 완료 조건
  - [x] 가격제한폭 금액 = 기준가 × 30%의 100원 미만 절사
  - [x] 상한가 = 기준가 + 금액, 하한가 = 기준가 - 금액
  - [x] 상·하한가 범위 밖 주문은 접수 거절 (접수는 ORD-02)
  - [x] 경계값 단위 테스트
  - [x] 결과는 100원 단위 정수, 같은 기준가는 항상 같은 결과, 경계 가격은 범위 안 (`PriceLimit.of(기준가)`, `contains`, `clamp`)
- 비고: 계산만 구현했다 (`market/domain/PriceLimit`). 거래일별 기준가·상·하한가는 MKT-06에서 `stock_daily_price`에 저장하고 `StockQueryService#getDailyPriceLimit`로 조회한다. ORD-02(범위 밖 거절)와 ORD-05(보호 가격 보정)가 이 결과를 사용한다.

### MKT-04 리그가 시작되면 모든 종목이 시초가 100,000원으로 거래를 시작한다
- Jira: ND-92
- 정책: [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: LEA-09
- 완료 조건
  - [x] 리그 시작 시 모든 종목 시초가 100,000원, 최초 기준가 = 시초가
- 결정: 리그 시작 UseCase(LEA-09)가 초기 자산 배분과 같은 트랜잭션에서 `StockOpeningService#open`을 호출해 `stock.current_price`를 시초가로 정하고, 1일차 `stock_daily_price` 행(기준가 = 시초가)을 함께 만든다

### MKT-05 체결이 발생하면 종목의 거래량이 갱신된다
- Jira: ND-98
- 정책: [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: ORD-03, MKT-04
- 내용: 체결 1건마다 order 체결 흐름이 정산·체결 기록과 같은 트랜잭션에서 market `StockExecutionService#applyExecution`을 직접 호출해 `stock_daily_price.volume`을 갱신한다
- 완료 조건
  - [x] 체결이 현재가를 바꾸지 않는다
  - [x] 거래일 거래량 = 체결 수량 합계 (체결 1건당 1회 합산)
- 결정: 이벤트(`TradeCompleted`)를 구독하지 않고 trade가 상위 모듈인 market을 직접 호출한다 (정책서 README)

### MKT-06 거래일이 바뀌면 종목의 종가가 확정되고 새 기준가가 적용된다
- Jira: ND-99
- 정책: [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: LEA-11, MKT-13
- 완료 조건
  - [x] 종가 = 거래일 종료 직전의 현재가 (거래량과 무관)
  - [x] 새 기준가 = 직전 종가, 거래량 초기화
  - [x] 거래일 전환과 체결·주가 변동의 순서 보장 (09:00 이전 체결과 뉴스 반영은 이전 거래일)
  - [x] 상·하한가 계산과 저장을 제거한다
- 결정: 종가는 마감 거래일이 끝난 뒤의 첫 주가 변동 직전 가격이고, 그런 변동이 없으면 전환 시점 `stock.current_price`다 (`stock_price_change.trading_day`로 구분)
- 결정: 거래일 시세 행은 리그 시작·전환 시 만든다 (`StockTradingDayService#changeTradingDay`, 거래일 번호는 league가 넘긴다)
- 결정: 09:00 이후 전환 처리 전에 들어온 주문은 거절하지 않는다. 주문 요청이 밀린 전환을 먼저 끝내고 새 거래일의 주문으로 처리한다 (trade `TradeService`). 전환 자체가 실패했을 때만 `213`을 응답한다

### MKT-07 리그가 종료되면 종료 시점의 현재가가 종료 평가 가격이 된다
- Jira: ND-115, ND-138
- 정책: [league.md#리그-결과](../../policies/v1/domain/league.md#리그-결과)
- 선행: MKT-13
- 완료 조건
  - [x] 종료 평가 가격 = 종료 시점의 현재가
  - [x] VWAP와 최소 평가 거래량 500주 계산을 제거한다
- 결정: 종료 상태인 리그의 저장된 `stock.current_price`를 읽는다 (`FinalEvaluationPriceService`). 종료 상태로 전환된 뒤에는 뉴스를 발행하지 않으므로 집계가 늦어지거나 재시도돼도 값이 같다
- 비고: order의 `TradeQueryService#getDailyTotal`·`findRecent`는 더 이상 쓰는 곳이 없다. order 쪽 정리 때 함께 지운다

### MKT-08 참여자는 리그 내 종목의 현재가, 등락률, 거래량 등 시세를 조회할 수 있다
- Jira: ND-105
- 정책: [market.md#시장](../../policies/v1/domain/market.md#시장)
- 선행: MKT-04
- 완료 조건
  - [x] 리그 내 종목 목록과 종목 상세: 이름, 소개, 현재가, 기준가, 등락액, 등락률, 거래량 (상·하한가 제거)
  - [x] 등락률 = (현재가 - 기준가) / 기준가 × 100, 소수점 둘째 자리에서 반올림하여 첫째 자리까지 표시 (정수여도 `0.0` 형태)

### MKT-09 상장자가 탈퇴해도 종목은 유지되고 계속 거래할 수 있다
- Jira: ND-67
- 정책: [member.md#회원-탈퇴](../../policies/v1/domain/member.md#회원-탈퇴)
- 선행: MBR-06, MKT-01
- 완료 조건
  - [x] 시작된 리그의 종목: 상장자가 탈퇴해도 그 사용자가 상장한 종목은 삭제되지 않고 정보(이름·소개·시세 등)가 그대로 유지된다 (대기실 종목은 LEA-17에서 폐기)
  - [x] 탈퇴한 상장자의 종목도 다른 참여자가 계속 매수·매도할 수 있다 (탈퇴자 본인의 보유분 거래 불가는 AST-07)

### MKT-10 사용자가 대기실에서 퇴장하면 해당 사용자의 종목이 삭제된다
- Jira: ND-82
- 정책: [league.md#대기실](../../policies/v1/domain/league.md#대기실)
- 선행: MKT-01, LEA-06
- 내용: Application 계층에 `leagueId`, `playerId`를 받는 사용자 종목 삭제 기능을 두고, 퇴장 UseCase가 호출한다. 리그 삭제 시 종목 전체 삭제는 `leagueId`만으로 처리하는 별도 기능이라 범위 밖
- 완료 조건
  - [x] 자진 퇴장, 방장의 참여자·대기자 삭제 시 해당 리그에서 그 사용자가 상장한 종목 삭제
  - [x] 대기실에 있는 회원의 탈퇴로 인한 퇴장도 동일하게 삭제 (LEA-17 구현 시 연동)
  - [x] 상장 전 대기자 퇴장은 삭제할 종목이 없어도 정상 처리
  - [x] 다른 리그의 같은 사용자 종목, 같은 리그의 다른 사용자 종목은 삭제하지 않음
  - [x] 삭제 후 해당 종목 이름은 같은 리그에서 다시 사용 가능
  - [x] 삭제 후 리그의 상장 종목 수·참여자 수 조회에 반영
  - [x] 퇴장 처리와 같은 트랜잭션에서 처리 (퇴장 롤백 시 삭제도 롤백)

### MKT-11 참여자는 리그 내 종목의 이름과 소개를 조회할 수 있다
- Jira: ND-68
- 정책: [market.md#종목-상장](../../policies/v1/domain/market.md#종목-상장)
- 선행: MKT-01, LEA-03
- 내용: 시장 탭의 종목 리스트(내 종목 / 친구 종목)와 종목 상세(소개, 상장자 이름, 내 종목이면 소개 수정 아이콘)에 쓰는 조회 API. 시세(현재가·등락률 등)는 MKT-08 범위
- 완료 조건
  - [x] `GET /api/leagues/{leagueId}/stocks`: 리그 종목 전체의 이름·소개·상장자 이름·내 종목 여부(`mine`) 조회
  - [x] `GET /api/leagues/{leagueId}/stocks/{stockId}`: 종목 하나의 이름·소개·상장자 이름·내 종목 여부 조회
  - [x] 리그에 입장한 회원(대기자 포함)만 조회 가능, 아니면 권한 없음
  - [x] 다른 리그의 종목은 조회되지 않음 (개별 조회는 종목 없음)
- TODO: 종목 조회 시 리그·플레이어 중복 조회 정리 (별도 스토리로 분리 예정). ND-85에서 종료 판정을 붙이며 `LeagueStockLookupService#viewerOf`가 `getPlayers`(리그·플레이어 전체 조회)에 이어 `requireAccessiblePlayer`(플레이어·리그 재조회)를 호출해, 요청마다 같은 데이터를 두 번 읽는다. 결과는 맞고 쿼리만 늘어난다. 권장: league application에 종료 판정을 포함한 리그 화면용 플레이어 조회(예: `getAccessiblePlayers`)를 두고, 본인 플레이어 ID는 `me` 항목에서 얻는다. 시세 조회(MKT-08, ND-105)도 같은 서비스를 쓴다

### MKT-12 종목은 상장 시 리그 내에서 겹치지 않는 프로필 색상을 배정받는다
- Jira: ND-118
- 정책: [market.md#종목-상장](../../policies/v1/domain/market.md#종목-상장)
- 선행: MKT-01, MKT-10, MKT-11
- 내용: 상장 시 색 번호(1~10)를 랜덤 배정하고, 종목 프로필이 나오는 응답에 `stockColor`(정수)로 내려준다. 번호와 hex 색의 매핑은 프론트가 맡는다
- 완료 조건
  - [x] 상장 시(방장 리그 생성 상장 포함) 같은 리그에서 아직 쓰지 않은 색 1~10 중 하나를 랜덤 배정
  - [x] 같은 리그 안에서 색 중복 불가 (`(league_id, color)` 유니크 제약)
  - [x] 대기실 퇴장으로 종목이 삭제되면 그 색은 같은 리그에서 다시 배정 가능
  - [x] 응답 필드명은 모든 곳에서 `stockColor`
    - [x] 리그 상세 `players[].stock` (REST·웹소켓 토픽)
    - [x] 종목 목록·개별 조회 (REST·웹소켓 토픽)
    - [x] 피드, 종목별 공시·뉴스 목록, 공시 상세
    - [x] 내 자산 `holdings[]` (REST·웹소켓 토픽)
    - [x] 주문 목록
    - [x] 리그 결과 `players[].holdings[]`
- 결정: 주문 상세, 리그 결과의 랭킹(`players[].stock`)과 `stocks[]`, 뉴스 상세에는 넣지 않는다 (화면에 색이 나오지 않음. 뉴스 상세는 디자인에 종목 이름·색이 없어 보류). 상장 응답·종목 수정 응답에도 넣지 않는다 (요청 범위 밖). 종목 객체 안에서도 `color`가 아니라 `stockColor`로 통일한다 (프론트 혼동 방지)
- 메모: `color` 컬럼은 nullable(`Integer`)이다. 색 배정 전 기존 종목은 `stockColor: null`로 응답하며 프론트가 기본색으로 처리한다. 새 상장의 색 배정은 NULL을 사용 중인 색으로 보지 않는다.
  - 운영(production, `ddl-auto` 기본값 none)은 스키마가 자동으로 바뀌지 않으므로 **배포 전에** 컬럼과 제약을 직접 추가한다 (컬럼 없이 배포하면 종목 조회 쿼리가 모두 실패): `ALTER TABLE stock ADD COLUMN color INTEGER;` / `ALTER TABLE stock ADD CONSTRAINT uk_stock_league_color UNIQUE (league_id, color);`. 제약 이름은 엔티티(`@UniqueConstraint(name = "uk_stock_league_color")`)와 같아 `ddl-auto: update`인 개발 서버에서도 중복 생성되지 않는다
  - 기존 종목 색 백필은 이번 배포에 포함하지 않고, PR 머지·배포 후 별도로 진행한다 (`color IS NULL`인 종목에만, 리그에서 쓰지 않은 색 중 랜덤 배정. SQL은 PR 본문 참고). 백필 전까지 기존 종목은 `stockColor: null`. NOT NULL은 백필 후 검토

### MKT-13 뉴스가 발행되면 호재·악재 강도에 따라 종목의 주가가 변동된다
- Jira:
- 정책: [market.md#주가-변동](../../policies/v1/domain/market.md#주가-변동)
- 선행: MKT-04, CNT-05, CNT-12
- 내용: 뉴스 발행 트랜잭션에서 contents가 market을 직접 호출해 `stock.current_price`를 바꾸고 `stock_price_change`에 변경 전후 가격을 기록한다. 현재가가 바뀌면 `CurrentPricesChanged`로 실시간 반영한다
- 완료 조건
  - [x] 강도 1~33은 3%, 34~66은 7%, 67~99는 12%를 호재면 올리고 악재면 내린다 (경계값 테스트)
  - [x] 변동 금액 = 반영 직전 현재가 × 변동률의 100원 미만 절사, 100원 미만이면 100원 적용
  - [x] 최저 주가 100원, 현재가가 100원이면 악재가 발행돼도 100원 유지
  - [x] 공시 기반 AI 뉴스와 제보 기반 AI 뉴스에 같은 기준을 적용하고, 하루 변동폭 제한이 없다
  - [x] 뉴스 발행과 주가 반영은 함께 성공하거나 함께 실패하고, 뉴스 1건은 한 번만 반영된다
  - [x] 같은 종목에 여러 뉴스가 발행되면 발행이 확정된 순서대로 1건씩 반영한다 (동시성 테스트)
  - [x] 매매·공시 반응·댓글은 주가를 바꾸지 않는다
  - [x] 공시나 뉴스를 삭제해도 이미 반영된 주가를 유지한다
  - [x] 상장자가 탈퇴한 종목도 제보 기반 AI 뉴스와 재시도 중이던 공시 기반 AI 뉴스로 주가가 변동된다
- 결정: 발행 트랜잭션이 리그 락(`LeagueTradingService#lockIfStarted`)을 먼저 잡고 뉴스 상태 변경과 주가 반영(`NewsPriceService#applyNews`)을 함께 처리한다. 체결·거래일 전환·리그 종료와 같은 락이라 발행 일시·이력 ID 순서가 반영 순서와 같다
- 결정: `stock_price_change.news_id` 유니크 제약으로 뉴스 1건은 한 번만 반영한다. 최저 주가라 가격이 그대로여도 이력을 남긴다
- 비고: 현재가 변경은 1초 주기 캐시 갱신이 감지해 `CurrentPricesChanged`로 알린다. 차트도 현재가 변동 이력을 기준으로 그린다 (WS-05, WS-06)
