# naspi

친구끼리 리그(방)를 만들어 각자 자신을 종목으로 상장하고, 7일간 가상 주식을 거래해 총자산 순위를 겨루는 서비스의 백엔드.

## 기술 스택

| 영역 | 기술 | 비고 |
|---|---|---|
| 언어/프레임워크 | Java 21, Spring Boot 4.0, Spring Web MVC | |
| 빌드 | Gradle | |
| 영속성 | Spring Data JPA, PostgreSQL | 로컬/테스트는 H2 |
| 인증 | Spring Security, 카카오 OAuth | |
| 세션 | Spring Session + Redis | 서버 무상태 유지, 세션은 Redis에 저장 (JWT 사용 안 함) |
| 검증 | Bean Validation | |
| API 문서 | springdoc-openapi (Swagger UI) 3.0.x | `/swagger-ui/index.html` |
| 코드 스타일 | Checkstyle (Google Java Style, 4칸 들여쓰기), Lombok | |
| 로깅 | Logback, Logstash JSON 포맷 | `development`, `production` 프로필에서만 JSON |
| 관측성 | Spring Boot Actuator, Micrometer(Prometheus), Micrometer Tracing + OpenTelemetry(OTLP), datasource-micrometer | management 포트 9090 (`/actuator/health`, `/actuator/prometheus`), 메인 포트에 `/livez`·`/readyz`. Grafana Alloy 가 수집 |
| 테스트 | JUnit 5, Spring Boot Test | |
| 이미지 저장소 | Google Cloud Storage (`google-cloud-storage`, libraries-bom) | 비공개 버킷 + V4 서명 URL. 인증은 ADC (GKE: Workload Identity, 키 파일 없음). 로컬·테스트는 파일 시스템 |
| 배포 | Jib → Docker Hub → k8s (GitOps manifest 레포) | GitHub Actions |

미정: AI 제공자(뉴스 생성), DB 마이그레이션 도구. 새 라이브러리 도입이나 위 스택 변경은 먼저 제안하고 승인받는다.

## 명령어

- 빌드: `./gradlew build`
- 테스트: `./gradlew test` / 단일: `./gradlew test --tests "kr.ject.naspi.order.SomeTest"`
- 린트: `./gradlew checkstyleMain checkstyleTest`
  - Google Java Style + 4칸 들여쓰기 (`config/checkstyle/google-checks-4space.xml`)
  - `maxWarnings = 0`: 경고 1개도 실패
- 로컬 이미지: `./gradlew jibDockerBuild`

작업을 마치기 전에 checkstyle과 관련 테스트가 통과하는지 확인한다. PR CI(`check.yml`, `test.yml`)가 같은 명령을 실행한다.

## 정책서 (필수)

- 현재 구현 대상 버전은 `docs/policies/CURRENT`에 적혀 있다 (`scripts/policy-version.sh`). 이하 `<ver>`.
- 기능 구현 전에 [docs/policies/README.md](docs/policies/README.md)와 해당 모듈의 `docs/policies/<ver>/domain/{모듈}.md`를 읽는다.
- 정책 원본은 `docs/policies/<ver>/policy.md` 하나다. 이전 버전 폴더는 동결되어 수정하지 않는다. `domain/*.md`는 여기서 생성되므로 직접 수정하지 않는다. 정책을 바꾸면 `policy.md`를 고친다. 커밋할 때 훅이 domain 파일을 자동 생성하고, 이슈 초안·ERD 영향 분석이 필요하면 커밋을 멈춘다 → `/sync-docs` 3~7단계 수행 후 `scripts/mark-docs-reviewed.sh`로 기록하고 다시 커밋한다.
- `docs/policies/roadmap.md`는 현재 버전 이후 참고용이므로 구현하지 않는다 (유동성 봇 외 추가 매매봇, 일일 요약 뉴스 등). 새 버전 시작은 `/sync-docs new v<N>`.
- 정책에 없거나 모호한 결정은 임의로 정하지 말고 질문한다.
- 정책과 코드가 어긋나면 정책서가 기준이다. 정책 변경이 필요하면 코드보다 문서를 먼저 고치자고 제안한다.

## 모듈 구조

패키지 기준 모듈러 모놀리스. 루트 패키지 `kr.ject.naspi`.

| 모듈 | 책임 |
|---|---|
| `member` | 카카오 로그인/회원가입, 회원 정보, 탈퇴 |
| `league` | 리그·대기실·참여자, 시작/종료, 거래일 전환 스케줄, 리그 결과 |
| `market` | 종목(상장), 시세(현재가·기준가·종가·거래량·차트), 가격제한폭 |
| `asset` | 현금·보유 주식, 예약/해제/정산, 초기 자산 배분, 자사주 최소 유지분 |
| `order` | 주문 접수, 호가창, 매칭·체결, 미체결 만료/취소 |
| `contents` | 공시, 공시 기반 AI 뉴스, 댓글, 호재/악재 반응 |
| `bot` | 매매봇. 현재는 리그별 유동성 봇 1개 (초기 주문, 30분 주기 주문 갱신). 봇 종류가 늘어나면 이 모듈에 전략을 추가한다 |
| `websocket` | 실시간 메시지 발행 (STOMP `/ws`, `/topic/**`). 도메인 이벤트·주기 조회 결과를 토픽으로 발행 |
| `global` | 애플리케이션 전역 처리: 예외 (`ErrorCode`, `NaspiRuntimeException`, `NaspiBizException`, `GlobalExceptionHandler`) |
| `common` | 여러 모듈이 공통으로 쓰는 코드: 응답 형식 (`Result`), 보안 설정 (`SecurityConfig`) |
| `admin` | 개발계 전용 조회 어드민 화면 (`/admin/**`, Thymeleaf, Swagger 계정 HTTP Basic). `local`·`development`·`test` 프로필에서만 등록된다. 경계 규칙의 예외로 다른 모듈의 domain 인터페이스까지 참조할 수 있지만, 의존은 단방향(어드민 → 기존 코드)이고 기존 코드는 어드민을 위해 수정하지 않는다. 어드민은 테스트 코드를 두지 않는다. 조회는 `EntityManager` 네이티브 쿼리로 한다.|

모듈 내부 구조:
```
{module}/
├── api/          웹 계층
│   └── {기능}/   Controller, Request·Response DTO(record), 그 기능의 웹 지원 코드 (예: member의 auth/ — 카카오 로그인·가입)
├── application/  Service·UseCase (유스케이스, 트랜잭션 경계)
├── domain/       Entity, 값 객체, 도메인 규칙, Repository 인터페이스
└── infra/        Repository 구현(Spring Data), 외부 연동
```

- 모듈 내부 의존 방향: `api → application → domain ← infra`. api는 application만, application은 domain만 참조한다. infra는 domain을 구현한다.
- Repository 인터페이스는 `domain`에 Spring 의존 없이 두고, 쓰는 메서드만 선언한다. infra에서 `interface XxxJpaRepository extends Repository<Xxx, Long>, XxxRepository`로 구현한다 (package-private, `JpaRepository` 상속 금지). JPQL 등 저장 기술에 묶인 쿼리는 infra 인터페이스에 둔다.
- 외부 모델 번역: 들어오는 데이터(요청 JSON, OAuth2 사용자 정보 등)는 api에서, 우리가 외부를 호출하는 코드는 infra에서 번역한다. application에는 외부 형식을 넘기지 않는다.
- `api/` 아래는 기능별 하위 패키지로 나누고, 기능 하나에 속한 웹 코드(Controller, Request·Response DTO, 보안 핸들러, 세션 접근, ArgumentResolver·어노테이션, 웹 설정)를 한 패키지에 모은다. `api/` 바로 아래에는 클래스를 두지 않는다.
- 하위 패키지는 기술 역할(`controller/`, `request/`, `resolver/`, `config/`)이 아니라 함께 바뀌는 기능 단위로 나눈다. 예: 카카오 로그인과 회원가입은 한 흐름이므로 로그인 핸들러·가입 Controller·DTO·가입 대기 세션·리졸버·설정을 모두 `auth/`에 둔다. 기능 안에서만 쓰는 클래스는 package-private으로 둔다.

### 경계 규칙

- 의존 방향: `member ← league ← market ← asset ← order ← bot`, `contents → league, market`. 상위 모듈(화살표 왼쪽) 참조는 가능하고, 하위 모듈 참조(반대 방향 import)는 금지한다.
- `application` 계층의 Service는 상위 모듈만 참조한다. 하위 모듈을 참조해야 하는 경우는 Service 대신 UseCase(`{module}/application/XxxUseCase`)로 작성하며, UseCase는 상위 모듈과 하위 모듈을 모두 참조할 수 있다.
- `websocket`은 최상위 소비자다 (`websocket → 도메인 모듈`). 어떤 모듈도 `websocket`을 import하지 않는다. 도메인 이벤트를 듣고 각 모듈 `application`으로 조회해 발행한다. 내부 구조는 다른 모듈과 같은 `api/application/domain/infra`이고, 토픽별 구현은 `application/topic/{도메인}/`에 둔다. 새 토픽은 기존 코드 수정 없이 리스너·`PeriodicTopic`·`TopicSubscriptionAuthorizer` 빈 추가로 만든다. 현재 내장 브로커라 단일 서버 전제이며, 다중 서버 시 `TopicMessagePublisher`를 Redis Pub/Sub 구현으로 교체한다.
- 다른 모듈의 `domain`/`infra`를 직접 참조하지 않고 해당 모듈의 `application` 서비스를 통해 접근한다.
- 하위 모듈의 후속 처리가 필요한 흐름(리그 시작, 회원 탈퇴, 거래일 전환, 리그 종료)은 그 흐름을 시작하는 모듈의 UseCase가 하위 모듈 `application`을 직접 호출한다. 하위 모듈이 상위 모듈의 이벤트를 구독하는 방식(역방향 이벤트)은 쓰지 않는다. Spring 이벤트는 `websocket` 발행과 모듈 내부 비동기 처리에만 쓴다. 목록은 정책서 README 참고.
- 자산(현금·주식)의 소유자는 `Member`가 아니라 리그 참여자(`Player`)다. 리그마다 자산이 분리되며, 봇도 `Player`(유형 봇, 회원 없음)로 리그에 추가되어 자산을 가진다. 봇은 대기실·참여 인원·상장·순위·결과 공개 대상이 아니다.
- `global`과 `common`에는 도메인 로직을 두지 않는다. 여러 모듈이 쓰는 도메인 개념은 소유 모듈에 두고 `application`을 통해 노출한다 (예: 거래일 계산은 `league`, 가격·호가 단위는 `market`).
- 새 공통 코드를 어디에 둘지 애매하면 임의로 정하지 말고 질문한다.
- 버전별 패키지(`v1`, `v2`)를 만들지 않는다.

## 도메인 용어

| 용어 | 의미 |
|---|---|
| 리그 | 방. 3~10명이 참여하는 7일간의 독립된 시장 |
| 방장 / 참여자 / 대기자 | 생성자 / 상장을 마친 사용자(방장 포함) / 입장했지만 상장 전인 사용자 |
| 플레이어 (`Player`) | 리그에 입장한 사용자를 나타내는 엔티티. 코드에서는 참여자를 `Player`로 쓴다 (`Participant` 사용 안 함). 대기자도 `Player` 행으로 존재하며 상장 완료 여부로 참여자와 구분한다 |
| 상장자 | 해당 종목을 상장한 참여자. 자사주 = 상장자가 보유한 자기 종목 |
| 거래일 | 매일 09:00 KST ~ 다음 날 09:00 KST 미만 |
| 시초가 / 기준가 / 종가 | 10,000원 / 직전 거래일 종가 / 거래일 마지막 체결가 |
| 예약 자산 | 미체결 주문에 묶인 현금·주식. 주문 가능 자산 계산에서 제외 |

## 코드 규칙

- 금액·수량은 `long`(원, 주 단위) 사용. 부동소수점 금지. 절사·반올림 규칙은 정책서의 계산식을 그대로 따른다.
- 시간은 KST 기준 정책이 많으므로 `Clock`을 주입받아 사용한다 (테스트에서 시각 고정).
- 일시 컬럼은 `LocalDateTime`(KST)으로 두고 이름을 `_at`으로 끝낸다. 일어난 일을 기록한 시각은 과거분사(`created_at`, `joined_at`, `started_at`), 미리 정해 둔 예정 시각은 3인칭 현재형(`starts_at`, `ends_at`)을 쓴다. 예: 리그 시작 버튼을 누른 시각은 `league.started_at`, 시작할 때 확정되는 종료 시각은 `league.ends_at`.
- 엔티티를 API 응답으로 직접 반환하지 않고 DTO(record)로 변환한다.
- API의 HTTP 메서드는 `GET`(조회)과 `POST`(생성·수정·삭제 등 상태 변경)만 쓴다. `PUT`, `PATCH`, `DELETE`는 보안상 쓰지 않는다 (CORS 허용 메서드도 `GET`, `POST`, `OPTIONS`로 제한). 수정·삭제는 동작이 드러나는 경로의 `POST`로 만든다 (예: `POST /api/members/me/name`, `POST /api/members/me/withdraw`).
- 정책 규칙을 검증하는 테스트는 `@DisplayName`에 정책 내용을 한글로 적는다.

## Git

- 브랜치: `feature/*`, `fix/*` → `development/{버전}`으로 PR. CI는 `development/**` 대상 PR에서 실행된다.
- 이슈는 Story(정책 기반 사용자 기능, `docs/issues/<ver>/`)와 Task(기술 작업, 정책 무관은 `docs/issues/tasks/`)로 나눈다. 형식은 `docs/issues/README.md` 참고.
- Jira 이슈 작업 브랜치는 `{타입}/{JIRA-KEY}` (예: `feature/ND-12`, `fix/ND-12`, `refactor/ND-12`). 한 브랜치에서 여러 이슈를 다루면 쉼표로 이어 쓴다 (예: `feature/ND-8,ND-28`). 작업하는 Story·Task의 `Jira:` 칸에 해당 키를 모두 기재한다.
  - Jira 키가 없는 브랜치(예: `feature/json-logging`)는 기재 대상이 아니다.
  - 검증: `scripts/check-issue-doc.sh` (커밋 전 훅에서 자동 실행, 미기재 시 커밋 차단). 키를 기재할 스토리가 불분명하면 질문한다.
  - PR 전에 `/story`로 완료 조건 구현·테스트 여부를 점검한다. 스토리 조회는 `scripts/find-story.sh <스토리 ID | Jira 키>`.
- **커밋 전에 항상 `./gradlew checkstyleMain checkstyleTest`를 실행하고, 통과하지 않으면 커밋하지 않는다.**
- 커밋 메시지는 한국어로 간결하게 작성한다 (예: `주문 체결 로직 추가`).
- 요청 없이 push하지 않는다.

## 하지 말 것

- `gradle.properties`, `.env*` 등 자격 증명 파일 읽기·출력·커밋 금지. `application.yaml`의 접속 정보는 환경 변수 플레이스홀더로만 둔다.
- `./gradlew jib` (Docker Hub push) 실행 금지. CI가 담당한다.
- `.github/workflows/`, `build.gradle`의 jib 설정은 요청이 있을 때만 수정한다.
