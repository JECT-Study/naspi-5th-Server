# [기반] 공통·인프라

> 모듈: `global` · 다른 모든 epic의 선행 작업 · Jira 유형: **Task** (v1 구현에 필요한 애플리케이션 공통 코드)

### GLB-01 클라이언트는 모든 API에서 일관된 형식의 오류 응답을 받는다
- Jira:
- 내용: 에러 코드 enum, 비즈니스 예외 클래스, `@RestControllerAdvice` 전역 예외 핸들러, Bean Validation 실패 응답 형식 통일
- 완료 조건
  - [x] 에러 응답 포맷(코드, 메시지, 필드 오류) 정의 및 문서화
  - [x] 검증 실패, 비즈니스 예외, 미처리 예외별 HTTP 상태 매핑 테스트

### GLB-02 비회원은 공개 API 외에는 접근할 수 없고, 회원은 인증 정보로 본인을 식별받는다
- Jira: ND-25
- 정책: [member.md#로그인-회원가입](../../policies/v1/domain/member.md#로그인-회원가입) — 서비스는 회원만 이용 가능
- 내용: Spring Session + Redis 기반 세션 인증, 인증 예외(401/403) 응답, 현재 회원 조회용 리졸버
- 완료 조건
  - [ ] 로그인 시 세션이 Redis에 저장되고, 서버 여러 대에서 같은 세션 공유
  - [x] 비인증 요청은 로그인/약관 등 공개 API 외 모두 401
  - [x] 컨트롤러에서 현재 회원 ID를 주입받을 수 있음
- 결정 필요: 세션 만료 시간, 세션 쿠키 설정(SameSite, Secure), CSRF 처리 방식

### GLB-03 시스템은 모든 시간 계산을 KST 기준의 주입 가능한 Clock으로 처리한다
- Jira:
- 내용: `Clock` 빈(Asia/Seoul) 등록, 테스트용 고정 Clock 지원
- 완료 조건
  - [x] 도메인/서비스 코드가 `LocalDateTime.now()` 대신 주입된 `Clock` 사용
  - [x] 테스트에서 시각 고정 가능

### GLB-04 Spring 이벤트는 websocket 발행과 모듈 내부 비동기 처리에 쓴다
- Jira:
- 내용: Spring 이벤트 발행/구독 규칙 정립 (트랜잭션 커밋 후 처리, 비동기 처리용 executor)
- 완료 조건
  - [ ] `@TransactionalEventListener` 사용 기준 문서화
  - [ ] 비동기 리스너 실패 시 로그 및 재시도 정책 정의

### GLB-05 사용자는 JPEG/PNG 이미지를 업로드할 수 있다
- Jira: ND-14
- 정책: [contents.md#공시](../../policies/v1/domain/contents.md#공시) — JPEG(.jpg/.jpeg), PNG
- 내용: 이미지 업로드/조회 추상화, 확장자·MIME 검증
- 완료 조건
  - [x] JPEG/PNG 외 형식 거절 (확장자·Content-Type·파일 시그니처 모두 일치)
  - [x] 로컬은 파일 시스템, 운영은 외부 저장소로 교체 가능한 구조 (`ImageStorage`: `GcsImageStorage` / `LocalImageStorage`)
  - [x] 이미지는 공시에 종속 (공시 1건 최대 4개, ERD `disclosure_image`). 별도 API 없이 공시 등록·조회·삭제에서 `ImageService` 호출
- 결정: 저장소는 GCS (비공개 버킷, V4 서명 URL 5분, Workload Identity), 파일 크기 1장 최대 5MB
- 결정: 이미지 전용 API는 두지 않는다. 등록은 공시 등록(CNT-01), 서명 URL은 공시 조회 응답(CNT-02), 삭제는 공시 삭제(CNT-03)에 포함
- 결정 필요: 크기 제한을 policy.md 에 반영

### GLB-06 시스템은 AI 모델을 호출해 텍스트를 생성할 수 있다
- Jira:
- 정책: [contents.md#뉴스---공시-기반-ai-뉴스](../../policies/v1/domain/contents.md#뉴스---공시-기반-ai-뉴스)
- 내용: LLM API 호출 클라이언트, 타임아웃·실패 예외 구분
- 완료 조건
  - [ ] 프롬프트/응답 파싱과 HTTP 호출 분리
  - [ ] 테스트용 Fake 클라이언트 제공
- 결정 필요: AI 제공자 및 모델

### GLB-07 개발자는 모듈 의존 방향을 어기면 테스트 실패로 바로 알 수 있다
- Jira:
- 내용: ArchUnit 또는 Spring Modulith로 모듈 의존 방향 위반 시 테스트 실패
- 완료 조건
  - [ ] `CLAUDE.md`의 의존 방향 규칙을 테스트로 강제

### GLB-08 개발자는 DB 스키마 변경 이력을 버전으로 관리할 수 있다
- Jira:
- 내용: Flyway 등 마이그레이션 도구 도입, 로컬 H2 / 운영 PostgreSQL 호환
- 결정 필요: `ddl-auto` 사용 범위

### GLB-09 시스템은 카카오 로그인 후 환경(dev, prod)별로 정해진 프론트 URL로만 이동시킨다
- Jira:
- 목적: 로그인을 시작한 출처(Referer) 기반 리다이렉트를 없애고, 이동 대상을 환경별 설정값으로 고정한다
- 배경: 프론트 개발계 배포 환경이 없어 로컬 프론트(`https://local.naspi.my:5173`)에서 dev 서버(`dev.api.naspi.my`)로 테스트하려고 임시로 출처 기반 이동을 넣었다 (`LoginRedirect`)
- 내용
  - `LoginRedirect`, `OriginSavingAuthorizationRequestResolver`를 제거하고, 성공·실패 핸들러가 설정된 URL로 바로 이동한다
  - `naspi.auth.redirect.*-path`를 전체 URL(`*-url`)로 되돌리고 `NASPI_LOGIN_*` 환경 변수로 주입한다
  - 환경별 값은 naspi-manifest overlay에 둔다: prod `common/overlay/prod/naspi-cm-common.yaml` (이미 있음), dev `common/overlay/dev/naspi-cm-common.yaml`
  - CORS 허용 출처(`NASPI_CORS_ALLOWED_ORIGINS`)는 환경별로 정리했다: dev `https://dev.naspi.my`만, prod `https://www.naspi.my,https://naspi.my` (`local.naspi.my`, `localhost` 제거)
- 선행: 프론트 개발계 배포 환경 구성 (완료: `https://dev.naspi.my`)
- 완료 조건 (확인 방법)
  - [ ] 로그인 성공·이름 입력·실패 시 Referer와 무관하게 설정된 URL로 이동한다 — `./gradlew test --tests "kr.ject.naspi.common.security.SecurityConfigTest" --tests "kr.ject.naspi.member.api.auth.KakaoLoginSuccessHandlerTest"`
  - [ ] 출처 기반 리다이렉트 코드가 남아 있지 않다 — `grep -rn "LoginRedirect\|OriginSavingAuthorizationRequestResolver" src/` 결과 없음
  - [ ] dev, prod ConfigMap에 각 환경의 `NASPI_LOGIN_*`, `NASPI_CORS_ALLOWED_ORIGINS` 값이 있다 — naspi-manifest에서 `kubectl kustomize common/overlay/dev`, `kubectl kustomize common/overlay/prod`
- 결정 필요: prod 리다이렉트 출처(`naspi.my` / `www.naspi.my`) 통일 (dev 리다이렉트 URL은 `https://dev.naspi.my`로 결정)

### GLB-10 브라우저·크롤러의 자동 요청은 로그인 세션에 영향을 주지 않는다
- Jira: ND-125
- 목적: Swagger UI 사용 중 브라우저가 자동으로 보내는 `/favicon.ico` 요청이 401을 받으며 세션이 무효화되어 `IllegalStateException: Session was invalidated`가 나는 문제를 막는다
- 내용
  - `/favicon.ico`, `/robots.txt`, `/.well-known/**`, `/apple-touch-icon*.png`를 별도 보안 체인에서 인증 없이 허용하고, 세션·요청 캐시를 쓰지 않는다 (`SecurityConfig.browserAutoRequestSecurityFilterChain`)
  - 응답할 리소스가 없으면 404로 응답한다
  - 모든 수집을 금지하고 어떤 정보도 수집·수정해서는 안 된다는 문구를 담은 `robots.txt`를 추가한다 (`src/main/resources/static/robots.txt`). local 프로필은 정적 리소스 경로를 `/local-images/**`로 바꿔 두어 404로 응답한다
- 완료 조건 (확인 방법)
  - [x] 자동 요청 경로는 인증 없이 404로 응답하고 세션 쿠키를 내리지 않는다 — `./gradlew test --tests "kr.ject.naspi.common.security.BrowserAutoRequestSecurityTest"`
  - [x] `/robots.txt`는 인증 없이 `User-agent: *`, `Disallow: /`로 응답한다 — `./gradlew test --tests "kr.ject.naspi.common.security.BrowserAutoRequestSecurityTest"`
  - [x] 다른 경로는 여전히 로그인을 요구한다 — `./gradlew test --tests "kr.ject.naspi.common.security.BrowserAutoRequestSecurityTest"`
  - [ ] dev 서버의 Swagger UI에서 API 호출 중 `Session was invalidated` 오류가 나지 않는다 — dev 배포 후 Swagger UI에서 확인
