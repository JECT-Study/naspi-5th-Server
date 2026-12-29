# 뉴스 기반 주가 개편: 남은 작업

`feature/news-price-trade` 브랜치 기준. 다 끝나면 이 파일은 지운다.

- 구현: contents 확인 항목(4장)을 빼고 끝났다. `development/1.0.0`의 #102, #103까지 합쳤다
- 운영: 아직 배포하지 않았고 DB도 없어 옮길 데이터가 없다. 아래 배포 절차는 **개발 서버** 기준이다

## 1. 순서

1. [ ] 브랜치 push, `development/1.0.0`으로 PR 생성
2. [ ] 프론트와 API 합의 (3장)
3. [ ] PR 리뷰와 CI 통과. **아직 병합하지 않는다**
4. [ ] 개발 DB 변환 (2장)
5. [ ] PR 병합 → 개발 서버에 새 버전 배포, 프론트도 함께 배포
6. [ ] 배포 후 확인 (5장)

> `development/**`에 병합되면 이미지 빌드와 dev manifest 태그 변경이 자동으로 실행된다(`build.yml`, `push-dev.yml`). 그래서 DB 변환을 **병합 전에** 끝내야 한다.

## 2. 직접 실행할 작업: 개발 DB 변환

파일: [db/v1-remove-order.sql](db/v1-remove-order.sql). 한 번만 실행한다.

1. [ ] 진행 중인 리그가 없고, 종료된 리그의 결과가 모두 저장됐는지 확인한다. 두 값이 모두 0이어야 한다

   ```sql
   select count(*) from league where status = 'STARTED';
   select count(*) from league l where l.status = 'ENDED'
       and not exists (select 1 from league_result r where r.league_id = l.id);
   ```

2. [ ] DB를 백업한다. 주문(`orders`)과 봇 호가(`bot_quote`)는 지워지고 되돌릴 수 없다
3. [ ] 기존 개발 서버를 내린다. ArgoCD가 자동으로 다시 띄우지 않는지 확인한다
4. [ ] SQL을 실행한다. 중간에 실패하면 전부 되돌아간다

   ```
   psql -v ON_ERROR_STOP=1 -f docs/db/v1-remove-order.sql
   ```

5. [ ] PR을 병합해 새 버전을 띄운다

- 기존 체결(`trade`)은 유지된다. 체결 1건이 매수자 행과 매도자 행 2개로 나뉜다
- 새 테이블 `stock_price_change`는 개발 서버가 뜰 때 자동으로 생긴다 (`ddl-auto: update`)
- SQL보다 새 버전이 먼저 뜨면 남아 있는 옛 필수 컬럼 때문에 체결·자산 저장이 실패한다

## 3. 프론트와 합의

[api/v1-news-price-changes.md](api/v1-news-price-changes.md)를 공유하고 아래를 정한다.

- [ ] 매수·매도 `POST /api/leagues/{leagueId}/trades`의 요청·응답 형식
- [ ] `requestId`를 만드는 시점. 주문 화면을 열 때 만들고, 체결에 성공하면 새로 만드는 것을 권한다
- [ ] 체결 내역 `GET /api/leagues/{leagueId}/trades`의 필드 이름
- [ ] `holdings[].orderableQuantity` 삭제. 코드에서는 이미 뺐다
- [ ] 체결 1건 상세 화면이 필요한지 (ORD-08). 지금은 API가 없고, 목록에 같은 정보가 있어 만들지 않는 것을 권한다
- [ ] 뉴스 응답에서 강도 `sentimentPercent`를 뺄지. 화면에는 호재·악재만 표시한다
- [ ] 배포 시점. 없어지는 API가 있어 함께 배포해야 한다

## 4. 담당자별 남은 일

### contents 담당자

- [ ] 이 브랜치에서 바뀐 contents 코드 확인: 강도 1~99%, 뉴스 발행과 동시에 주가 반영, 두 뉴스의 프롬프트와 응답 스키마
- [ ] CNT-08의 미체크 조건 3개 확인 후 체크: 뉴스 목록, 뉴스 상세, 제보자 이름 별도 필드. 제보자 이름은 #103에서 구현됐다

### Jira·이슈 문서

- [ ] MKT-13, AST-09의 Jira 키를 만들어 `Jira:` 칸에 기재
- [ ] ORD-08은 3장의 결정에 따라 폐기하거나 구현
- [ ] 폐기한 스토리(제목에 취소선)의 Jira 이슈 정리

## 5. 배포 후 확인

자동 테스트로 확인하지 못한 것이다. 실제 AI 호출과 GCS 테스트는 로컬에서 건너뛰었다.

- [ ] 리그 시작 직후 모든 종목의 현재가가 100,000원이고 초기 주식이 균등하게 배분된다
- [ ] 공시를 작성하면 AI 뉴스가 발행되고, 호재면 오르고 악재면 내린다 (3%, 7%, 12% 중 하나)
- [ ] 제보로 만든 뉴스도 주가를 바꾸고, `reporterName`이 따로 온다
- [ ] 주가가 바뀌면 새로고침 없이 종목 시세, 내 자산, 차트가 바뀐다
- [ ] 매수·매도가 현재가로 바로 체결되고, 체결만으로는 주가가 바뀌지 않는다
- [ ] 같은 `requestId`로 두 번 보내면 한 번만 체결된다
- [ ] 변환 전 체결이 있는 종료된 리그의 결과 화면이 정상으로 열린다
- [ ] 다음 날 09:00에 거래일이 바뀌고 일일 랭킹이 갱신된다
- [ ] Swagger UI(`/swagger-ui/index.html`)에 새 API가 보이고 주문·호가 API가 없다

## 6. 나중에

- 운영 첫 배포: 운영은 테이블을 자동으로 만들지 않으므로, 배포 전에 DB와 전체 테이블을 만들어야 한다 (DB 마이그레이션 도구는 GLB-08에서 결정). 2장의 변환 SQL은 운영에서 실행하지 않는다
- [design/kafka.md](design/kafka.md): 이전 주문 구조 기준이라 상단에 안내만 달았다. Kafka를 도입할 때 다시 쓴다
