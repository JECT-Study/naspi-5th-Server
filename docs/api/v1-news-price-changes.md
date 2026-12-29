# API 변경점: 뉴스 기반 주가 개편 (v1)

뉴스로 주가가 바뀌고 주문이 현재가로 즉시 체결되도록 정책이 바뀌면서 달라지는 REST API와 웹소켓 토픽을 정리한다. 여기에 없는 API의 요청·응답 형식은 그대로다.

- 정책: [policy.md](../policies/v1/policy.md)
- 상태 표시
  - **확정**: 정책이나 팀 결정으로 정해졌다
  - **제안**: 형식을 프론트와 합의해야 한다. 매수·매도와 체결 내역은 제안 형식으로 먼저 구현했고, 합의 결과에 따라 바꾼다
- 구현 여부: 표에 "코드 반영"이 있거나 5장에 `O`로 표시한 변경은 코드, Swagger, [docs/ws](../ws)에 반영됐다. 제보자 이름(`reporterName`)과 `title`·`body`에서 제보자 이름을 빼는 것은 구현 전이다

## 1. 한눈에 보기

| 구분 | API·토픽 | 변경 | 상태 | 스토리 |
|---|---|---|---|---|
| 삭제 | `POST /api/leagues/{leagueId}/orders/limit` | 지정가 주문 없음 | 확정 (코드 반영) | ORD-02 |
| 삭제 | `POST /api/leagues/{leagueId}/orders/market` | 새 주문 API로 대체 | 확정 (코드 반영) | ORD-02 |
| 삭제 | `POST /api/leagues/{leagueId}/orders/{orderId}/cancel` | 취소할 주문이 없음 | 확정 (코드 반영) | ORD-07 |
| 삭제 | `GET /api/leagues/{leagueId}/stocks/{stockId}/orderbook` | 호가창 없음 | 확정 (코드 반영) | ORD-12 |
| 삭제 | `/topic/leagues/{leagueId}/stocks/{stockId}/orderbook` | 호가창 없음 | 확정 (코드 반영) | WS-02 |
| 신규 | `POST /api/leagues/{leagueId}/trades` | 현재가 매수·매도 | 제안 (코드 반영) | ORD-02 |
| 대체 | `GET /api/leagues/{leagueId}/orders` → `GET /api/leagues/{leagueId}/trades` | 체결 내역만 조회 | 제안 (코드 반영) | ORD-13 |
| 삭제 | `GET /api/leagues/{leagueId}/orders/{orderId}` | 목록과 정보가 같음 | 제안 (코드 반영) | ORD-08 |
| 필드 삭제 | `GET /api/leagues/{leagueId}/assets/me`, `.../players/{playerId}/assets` 토픽 | `orderableDeposit` | 확정 (코드 반영) | AST-02, WS-03 |
| 필드 삭제 | 위와 같음 | `holdings[].orderableQuantity` | 제안 (코드 반영) | AST-02, WS-03 |
| 필드 삭제 | `GET /api/leagues/{leagueId}/stocks`, `.../stocks/{stockId}`, `.../stocks` 토픽 | `upperLimitPrice`, `lowerLimitPrice` | 확정 (코드 반영) | MKT-08, WS-01 |
| 필드 추가 | 뉴스 목록·상세, 통합 피드 | 제보자 이름 | 확정 (필드 이름은 제안) | CNT-08 |
| 값 삭제 | `.../players/{playerId}/alerts` 토픽 | `TRADE_EXECUTED`, `ORDER_EXPIRED` | 확정 (코드 반영) | WS-04 |

## 2. 주문·체결

주문은 전량 즉시 체결되므로 주문 1건이 체결 1건이다. 서버는 `orders`를 두지 않고 `trade`만 저장하며, API에서도 `orderId`가 없어지고 `tradeId`를 쓴다.

### 2.1 매수·매도 (제안)

`POST /api/leagues/{leagueId}/trades`

요청

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| `stockId` | Long | O | 종목 ID |
| `side` | String | O | `BUY` 매수, `SELL` 매도 |
| `quantity` | Long | O | 주문 수량 (1주 이상) |
| `requestId` | String | O | 중복 요청 방지용 ID (1~64자). 클라이언트가 주문마다 새로 만들고, 같은 주문을 재시도할 때는 같은 값을 보낸다 (**확정**) |

```json
{ "stockId": 1, "side": "BUY", "quantity": 10, "requestId": "0b9f6c1e-6a55-4d0e-9a3c-0f6f3f0f7a11" }
```

- 더블 클릭이나 재시도로 같은 `requestId`가 다시 오면 새로 체결하지 않고 처음 체결 결과를 그대로 응답한다. 더블 클릭의 두 요청이 서로 다른 값을 보내면 막을 수 없으므로, 값은 클릭할 때가 아니라 주문 화면을 열 때 만들고 체결에 성공하면 새로 만든다
- 가격은 보내지 않는다. 서버가 처리하는 시점의 현재가로 체결되므로 화면에 보이던 가격과 다를 수 있다. 가격이 달라졌다는 이유로 거절하지 않는다 (**확정**)
- 주문 전 금액은 "예상 체결 금액"으로 표시하고, 체결 후에는 응답의 `price`, `amount`를 표시한다. 예상과 달라졌을 때의 안내 방식은 프론트가 정한다

응답 `data`

| 필드 | 타입 | 설명 |
|---|---|---|
| `tradeId` | Long | 체결 ID |
| `stockId` | Long | 종목 ID |
| `side` | String | `BUY`, `SELL` |
| `price` | Long | 체결 단가 (원) |
| `quantity` | Long | 체결 수량 (주). 요청 수량과 항상 같다 |
| `amount` | Long | 체결 금액 (원) = 체결 단가 × 체결 수량 |
| `executedAt` | String | 체결 일시 (KST) |

기존 응답의 `orderId`, `status`, `remainingQuantity`는 없어진다. 대기·부분 체결·취소 상태가 없으므로 성공 응답은 곧 전량 체결이다.

### 2.2 체결 내역 (제안)

`GET /api/leagues/{leagueId}/trades?stockId={stockId}`

- `stockId`는 선택. 없으면 전체 종목을 조회한다
- 기존 `status` 파라미터는 없어진다. 대기 주문 목록이 없기 때문이다
- 진행 중인 리그에서 본인의 체결만, 최신순으로 조회한다

응답 `data.trades[]`

| 필드 | 이전 (`orders[]`) | 변경 |
|---|---|---|
| `tradeId` | `orderId` | 대체 |
| `stockId`, `stockName`, `stockColor`, `side` | 같음 | 유지 |
| `executedAt` | `orderedAt` | 대체. 체결 일시 |
| `price` | `executionPrice` | 대체. 단가가 하나뿐이라 평균이 아니다 |
| `quantity` | `quantity`, `filledQuantity` | 체결 수량 하나로 합침 |
| - | `type`, `price`(지정가), `pendingQuantity`, `canceledQuantity`, `averagedPrice` | 삭제 |

### 2.3 상세 (제안: 삭제)

`GET /api/leagues/{leagueId}/orders/{orderId}`가 주던 체결 여러 건, 취소 내역, 대기 수량이 모두 없어져 목록과 정보가 같다. 상세 화면은 목록 항목으로 그릴 수 있다. 별도 조회가 필요하면 프론트에서 알려준다.

## 3. 자산·종목

### 3.1 내 자산

`GET /api/leagues/{leagueId}/assets/me`, `/topic/leagues/{leagueId}/players/{playerId}/assets`

| 필드 | 변경 | 상태 | 대신 쓸 값 |
|---|---|---|---|
| `orderableDeposit` | 삭제 | 확정 (코드 반영) | `deposit`. 미체결 주문이 없어 묶이는 현금이 없다 |
| `holdings[].orderableQuantity` | 삭제 | 제안 (코드 반영) | `holdings[].quantity`. 묶이는 주식과 자사주 최소 유지분이 없어 항상 같다 |

- 최대 매수 가능 수량은 `deposit ÷ 현재가`(소수점 버림)로 계산한다
- 종목 화면의 내 보유 현황(평균 매입가, 보유 수량, 평가 금액, 평가 손익, 수익률)은 별도 API 없이 `holdings[]`에서 `stockId`가 같은 항목을 쓴다 (AST-09)
  - 항목이 없으면 보유 수량이 0주다. 평가 손익과 수익률은 표시하지 않는다
  - 실시간 갱신은 내 자산 토픽으로 받는다. `holdings[]` 형식이 같다

### 3.2 종목

`GET /api/leagues/{leagueId}/stocks`, `GET /api/leagues/{leagueId}/stocks/{stockId}`, `/topic/leagues/{leagueId}/stocks`

- `upperLimitPrice`, `lowerLimitPrice`를 삭제한다. 가격제한폭이 없다 (코드 반영)
- `currentPrice`는 체결이 아니라 뉴스가 발행될 때 바뀐다

### 3.3 차트

`GET /api/leagues/{leagueId}/stocks/{stockId}/candles`와 차트 토픽은 형식과 봉 단위가 그대로고 값의 기준만 바뀐다 (코드 반영).

| 필드 | 이전 | 변경 |
|---|---|---|
| `openPrice` | 구간 첫 체결가 | 봉 시작 시점의 현재가 |
| `highPrice`, `lowPrice`, `closePrice` | 체결가 기준 | 뉴스로 바뀐 현재가 기준 |
| `volume` | 체결 수량 합계 | 같음 |

## 4. 뉴스·알림

### 4.1 뉴스

`GET /api/leagues/{leagueId}/stocks/{stockId}/news`, `.../news/{newsId}`, `GET /api/leagues/{leagueId}/feed`

| 필드 | 변경 | 상태 |
|---|---|---|
| `reporterName` (String, nullable) | 추가. 제보 기반 AI 뉴스의 제보자 이름이고, 공시 기반 AI 뉴스는 `null` | 추가는 확정, 이름은 제안 |
| `title`, `body` | 제보자 이름이 더는 들어가지 않는다. 화면에서 `reporterName`으로 따로 표시한다 | 확정 |
| `sentimentPercent` | 값 범위가 0~100에서 1~99로 바뀐다. 화면에는 표시하지 않고 `sentiment`(호재·악재)만 표시한다 | 확정 |

- `sentimentPercent`는 공시 상세의 `news`에도 있다. 화면에 쓰지 않으므로 응답에서 뺄지 프론트와 정한다 (제안: 삭제)
- 탈퇴한 제보자의 `reporterName`은 `탈퇴한 사용자`다 ([member.md#회원-탈퇴](../policies/v1/domain/member.md#회원-탈퇴))

### 4.2 알림

`/topic/leagues/{leagueId}/players/{playerId}/alerts`

- `TRADE_EXECUTED`, `ORDER_EXPIRED`가 더는 오지 않는다. 체결 결과는 매수·매도 응답으로 받는다
- `TRADING_DAY_CHANGED`는 거래일이 바뀔 때 구독자 모두에게 온다. 이전에는 주문이 만료된 사용자가 대신 `ORDER_EXPIRED`를 받았다
- 뉴스 알림(`NEWS_PUBLISHED`, `NEWS_SKIPPED`, `NEWS_FAILED`)과 `LEAGUE_ENDED`는 그대로다

## 5. 형식은 같고 값이 바뀌는 것

| 대상 | 이전 | 변경 | 코드 반영 |
|---|---|---|---|
| 시초가 | 10,000원 | 100,000원 | O |
| 초기 자산 | 자기 종목 2,500주 이상 + 다른 종목 균등 | 모든 종목 `950 ÷ 참여자 수`주 + 나머지 현금 | O |
| 현재가 `currentPrice` | 마지막 체결가 | 뉴스로만 변동 | O |
| 거래일 종가 (다음 날 `basePrice`) | 마지막 체결가 | 거래일 종료 직전 현재가 | O |
| 일일 랭킹의 탈퇴한 참여자 | 탈퇴하면 바로 순위에서 빠짐 | 다음 갱신(09:00)까지 순위를 유지하고 `name`만 `탈퇴한 사용자`로 바뀜 | O |
| 리그 결과 `finalEvaluationPrice` | 마지막 거래일 거래량 가중 평균가 | 종료 시점 현재가 | O |

## 6. 오류 코드

| 코드 | 의미 | 변경 | 상태 |
|---|---|---|---|
| `401` | 현금 부족 | 유지 | 확정 |
| `402` | 보유 수량 부족 | 유지 | 확정 |
| `501` | 주문 수량 1주 미만 | 유지 | 확정 |
| `403` | 자사주 최소 유지분 | 삭제. 자사주도 전량 매도할 수 있다 | 확정 (코드 반영) |
| `500` | 주문 가격 단위 오류 | 삭제. 가격을 받지 않는다 | 확정 (코드 반영) |
| `502` | 처리할 수 없는 주문 상태 | 삭제. 주문 상태가 없다 | 확정 (코드 반영) |
| `503` | 상·하한가 범위 초과 | 삭제 | 확정 (코드 반영) |
| `504` | 주문을 찾을 수 없음 | 상세 API를 없애면 함께 삭제 | 제안 (코드 반영) |
| `200` | 리그 이름 규칙 위반 | 유지. 이모지가 들어 있어도 거절한다 (리그 생성, 리그 이름 수정). 안내 문구가 바뀐다 | 확정 (코드 반영) |
| `300` | 종목 이름 규칙 위반 | 유지. 이모지가 들어 있어도 거절한다 (상장, 대기실 종목 수정, 리그 생성) | 확정 (코드 반영) |
| `213` | 거래일 전환 중 | 09:00 직후 주문을 거절하지 않고 새 거래일의 주문으로 처리한다. 서버의 거래일 전환이 실패했을 때만 응답한다 | 확정 (코드 반영) |

## 7. 프론트와 정할 것

1. 매수·매도 API의 경로와 요청·응답 형식 (2.1). `requestId`는 추가하기로 확정했고, 만드는 시점(2.1)만 맞추면 된다
2. 체결 내역 API의 경로와 필드 이름 (2.2). 상세 API(2.3)는 지금 없으며, 필요하면 새로 만든다
3. `holdings[].orderableQuantity` 삭제 확인 (3.1). 코드에서는 이미 뺐다
4. `reporterName` 필드 이름, `sentimentPercent`를 응답에서 뺄지 (4.1)
5. 배포 시점. 삭제되는 API가 있어 프론트와 백엔드를 함께 배포해야 한다
