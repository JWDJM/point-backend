# point-backend

금융 포인트 플랫폼 백엔드 — **서비스 4개 + DB 마이그레이션 Job** (Java 21 / Spring Boot 4, point-infra ADR-0024)

| 모듈 | 역할 | 포트 | DR 배포 |
|---|---|---|---|
| `user-service` | 회원가입·로그인·토큰 재발급·로그아웃, JWT(RS256) 발급·JWKS, 내 정보 (`user_service` 계정 — users 스키마) | 8080 | ✅ |
| `point-command` | 포인트 사용 + 보상 Stream 적립 (원장 쓰기 전담, `point_command` 계정 — 원장은 INSERT 만). 보상 Stream consumer group `point-ledger` | 8082 | ✅ (Stream consumer 는 DR 에서 비활성) |
| `point-query` | 포인트 잔액·내역·원장 집계·`/api/health` (조회 전용, `point_query` 계정 + read-only 커넥션) | 8083 | ✅ |
| `event-service` | 출석·퀴즈·대기열 (Redis — 판정 + 보상 Stream 기록) | 8081 | ❌ (DR 시 점검) |
| `db-migration` | Flyway 마이그레이션 실행 후 종료 (SQL 원본: `db-migration/src/main/resources/db/`). 서비스는 Flyway 를 실행하지 않는다 | — | ✅ (K8s Job) |
| `libs/common` | 서비스 공통 라이브러리 — 응답 형식 `{code, data, message}`, 에러 코드 계약(`ErrorCode`), `@LoginUser` (실행 모듈 아님) | — | (각 서비스에 포함) |

- 설계 문서·ADR: [point-infra/docs](https://github.com/ZZGG2/point-infra/tree/main/docs)
- API 계약: [`api/openapi.yaml`](api/openapi.yaml) · 보상 Stream 항목 스키마: [`api/events/`](api/events/)

## 로컬 실행
상세 가이드 (Windows, 데모 시나리오 포함): 상위 폴더의 `LOCAL-DEV.md`
```bash
docker compose up -d                      # PostgreSQL, Redis
./gradlew :db-migration:bootRun           # DB 스키마·데모 시드 적용 후 종료 (= make migrate). 마이그레이션 추가 시 다시 실행
./gradlew :user-service:bootRun           # :8080  (= make run-user, Windows: .\gradlew.bat) — 다른 서비스가 local 에서 이 JWKS 로 검증하므로 먼저
./gradlew :point-command:bootRun          # :8082
./gradlew :point-query:bootRun            # :8083
./gradlew :event-service:bootRun          # :8081
```

## 현재 구현 범위
| 기능 | 상태 |
|---|---|
| 포인트 잔액/내역/사용 API (멱등키, 행 잠금, 음수 잔액 차단) | ✅ |
| 퀴즈 선착순 (Redis Lua: 마감·중복·재고 원자 처리) | ✅ |
| 퀴즈 당첨·출석 보상 → Redis Stream → point-command consumer group → 원장 멱등 반영 (즉시, point-infra ADR-0018·0019) | ✅ |
| 로컬 데모 데이터 / 데모 이벤트 자동 생성 | ✅ (`local` 프로필) |
| 운영·인프라 검증 API `/api/system/{user,point-command,point-query,event}/{info,whoami}`, `/api/system/point-query/ledger` — Pod·DB·Redis·원장 반영 Stream 상태, 원장 집계 | ✅ (`OPS_API_ENABLED=false` 로 끔) |
| 회원가입·로그인 (JWT RS256 access token + HttpOnly refresh 쿠키, rotation) — point-command·point-query·event-service 는 공개키로 자체 검증 | ✅ |
| 자산조회, 고객센터, 대기열 | ⏳ |
| DLQ, 대사 배치, Testcontainers 통합 테스트 | ⏳ |

## 인증 설정
| 환경변수 | 서비스 | 설명 |
|---|---|---|
| `JWT_PRIVATE_KEY` | user-service | RS256 서명 키 (PKCS#8 PEM). **local 외 프로필은 필수** — local 에서 비우면 임시 키 생성 |
| `JWT_PUBLIC_KEY` | point-command·point-query·event-service | 위 키의 공개키 (X.509 PEM). 운영은 이것으로 검증 |
| `JWT_JWK_SET_URI` | point-command·point-query·event-service | local 기본값 `http://localhost:8080/api/auth/jwks.json` (user-service 임시 키 조회) |
| `JWT_ACCESS_TTL` / `JWT_REFRESH_TTL` | user-service | 기본 15m / 14d |
| `AUTH_COOKIE_SECURE` | user-service | refresh 쿠키 Secure (기본 true, local 프로필은 false) |

키 생성 예: `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt.pem` → 공개키 `openssl pkey -in jwt.pem -pubout`

## 배포 흐름
`main` 머지 → 이미지 빌드·스캔 → ECR + Artifact Registry 이중 푸시 → **point-infra에 태그 bump PR 자동 생성** → 머지 시 ArgoCD 배포
