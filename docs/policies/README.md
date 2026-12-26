# 정책서

**현재 구현 대상: [`CURRENT`](CURRENT) 파일에 적힌 버전** (`scripts/policy-version.sh`로 확인)

기능을 구현하기 전에 현재 버전의 모듈 정책 파일을 확인한다.
버전마다 폴더(`v1/`, `v2/` ...)에 정책서 전체본을 둔다. 이전 버전은 동결되어 수정하지 않으며, 새 버전은 `/sync-docs new v<N>`으로 시작한다.
[roadmap.md](roadmap.md)는 이후 버전(유동성 봇 외 추가 매매봇, 추가 뉴스 유형 등)을 포함한 전체 기획 참고용이며 구현 대상이 아니다. 현재 버전과 roadmap이 다르면 현재 버전을 따른다.

## v1 모듈별 정책

원본은 [v1/policy.md](v1/policy.md) 하나다. 아래 모듈별 파일은 원본에서 생성되므로 직접 수정하지 않는다.
정책을 바꾸면 `policy.md`만 고치고 `/sync-docs`로 domain 파일·이슈 초안·ERD를 맞춘다.

| 모듈 | 파일 | 범위 |
|---|---|---|
| `member` | [v1/domain/member.md](v1/domain/member.md) | 카카오 로그인/회원가입, 이름, 회원 탈퇴 |
| `league` | [v1/domain/league.md](v1/domain/league.md) | 리그 생성·초대, 대기실, 시작·운영 기간·종료, 리그 결과 |
| `market` | [v1/domain/market.md](v1/domain/market.md) | 종목 상장, 거래일, 시세(현재가·기준가·종가·거래량), 가격제한폭 |
| `asset` | [v1/domain/asset.md](v1/domain/asset.md) | 초기 자산 배분, 주문 가능 자산·예약·정산, 자사주 최소 유지분 |
| `order` | [v1/domain/order.md](v1/domain/order.md) | 지정가·시장가 주문, 체결 원칙, 자전거래 금지, 미체결 만료·취소 |
| `contents` | [v1/domain/contents.md](v1/domain/contents.md) | 공시, 공시 기반 AI 뉴스, 댓글 |
| `bot` | [v1/domain/bot.md](v1/domain/bot.md) | 유동성 봇 구성, 초기 주문, 주기 주문 갱신, 자전거래 예외 |

## 모듈 간 의존 방향

```
member ← league ← market ← asset ← order ← bot
                     ↖ contents
```

상위 모듈(화살표 왼쪽) 참조는 가능하고 하위 모듈 참조는 금지한다.
`application` 계층의 Service는 상위 모듈만 참조하고, 하위 모듈을 참조해야 하는 경우는 UseCase(`XxxUseCase`)로 작성한다. UseCase는 하위 모듈도 참조할 수 있다.
하위 모듈의 후속 처리가 필요한 흐름은 그 흐름을 시작하는 모듈의 UseCase가 하위 모듈 `application`을 같은 트랜잭션에서 직접 호출한다. 하위 모듈이 상위 모듈의 이벤트를 구독하는 방식(역방향 이벤트)은 쓰지 않는다.

| 흐름 | 시작 (UseCase) | 후속 처리 |
|---|---|---|
| 리그 시작 | league (`LeagueStartUseCase`) | league: 유동성 봇 플레이어 생성 / asset: 초기 자산 배분 (봇 포함) / market: 시초가 적용 / bot: 초기 주문 접수·예약 (거래 개시 전, BOT-01) |
| 회원 탈퇴 | member (`MemberWithdrawalUseCase`) | league: 대기실 퇴장, 시작된 리그 플레이어에 탈퇴 일시 기록 / order: 미체결 주문 취소 (예약 해제 포함) → asset: 진행 중인 리그의 유동성 봇에게 현금·보유 주식 승계 (AST-07, 주문 취소 뒤 순서 보장, 종료된 리그는 승계 없음) / market: 처리 없음 (상장 종목은 그대로 남아 계속 거래, MKT-09) |
| 거래일 전환 (매일 09:00 KST) | league (`TradingDayChangeUseCase`) | market: 종가 확정·기준가 적용 / asset: 확정 종가로 총자산 집계 (AST-08) → league: 거래일별 자산 집계 저장 (LEA-18, 탈퇴자 포함) / order: 미체결 만료 / bot: 새 기준가로 봇 주문 접수·예약 (거래 개시 전, 마지막 전환 뒤 1회, BOT-05) |
| 리그 종료 (매분 확인, 종료 시각 도달 리그) | league (`LeagueEndUseCase`) | ① league: 종료 상태 전환·초대 코드 폐기 (별도 트랜잭션, 먼저 커밋) → `LeagueEnded` 발행 ② 집계 (종료 상태이고 결과 스냅샷이 없는 리그, 실패 시 매분 재시도): league: 밀린 거래일 전환 보정 / market: 7일차 종가 확정 / order: 미체결 전체 취소 (예약 해제 포함) / market: 종료 평가 가격 (MKT-07) / asset: 총자산 집계 (AST-08) / league: 7일차 거래일별 자산 집계 저장 (LEA-18, 같은 집계 재사용, 탈퇴자 포함) / league: 결과 산정·스냅샷 저장 (LEA-13, 종료 전 탈퇴자 제외). 스냅샷 저장이 집계 완료 기준 |

체결 시 market 현재가·거래량 갱신은 order가 상위 모듈인 market을 직접 호출한다.

Spring 이벤트는 `websocket` 발행과 모듈 내부 비동기 처리에만 쓴다.

| 이벤트 | 발행 | 구독 |
|---|---|---|
| 체결 (`TradeExecuted`) | order | websocket: 매수자·매도자 자산, 그 종목 호가·캔들, 리그 종목 시세 발행 (커밋 이후, [설계](../design/asset-realtime.md)), 대기 주문 주인에게 체결 알림 |
| 지정가 주문 접수 (`OrderPlaced`) | order | websocket: 주문자 자산, 그 종목 호가 발행 (커밋 이후) |
| 주문 취소·만료 (`OrderCanceled`) | order | websocket: 주문자 자산, 그 종목 호가 발행 (커밋 이후. 리그 종료 일괄 취소는 호가 발행 안 함) |
| 현재가 변경 (`CurrentPricesChanged`) | market | websocket: 그 리그 구독자 전원의 자산, 구독 중인 종목 호가 다시 발행 |
| 종목 상장 (`StockListed`) | market | websocket: 그 리그 상세 발행 (커밋 이후, 대기실 실시간 반영. 상장자의 대기자 → 참여자 전환은 상장 흐름이 league를 직접 호출) |
| 공시 게시 (`DisclosurePublished`) | contents | contents: AI 뉴스 비동기 생성 |
| 제보 작성 (`ReportSubmitted`) | contents | contents: 제보 기반 AI 뉴스 비동기 생성 |
| 뉴스 생성 완료 (`NewsGenerationCompleted`) | contents | websocket: 원문 작성자(공시 작성자, 제보자)에게 뉴스 생성 결과 알림 (커밋 이후) |
| 거래일 전환 (`TradingDayChanged`) | league | websocket: 그 리그 구독자에게 거래일 갱신 알림 (주문 만료자는 주문 취소 알림, 커밋 이후. 리그 종료 처리 중 보정에서는 발행 안 함) |
| 리그 종료 (`LeagueEnded`) | league (`LeagueEndScheduler`, 종료 상태 전환 커밋 직후 트랜잭션 밖. 전환 때 한 번만 발행) | websocket: 리그 종료 알림 `LEAGUE_ENDED` (`@EventListener` + 비동기, WS-04) |

## 작성 규칙

- 정책이 비어 있거나 모호하면 구현자가 임의로 정하지 않고 질문한다. 결정되지 않은 사항은 해당 파일의 `미정 사항` 섹션에 기록한다.
- 다른 모듈의 정책은 내용을 복사하지 말고 링크로 참조한다.
- v2 정책은 `v2/` 디렉터리에 같은 모듈 단위로 작성한다.
