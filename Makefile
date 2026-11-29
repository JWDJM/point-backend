.PHONY: local-up local-down migrate run-user run-point-command run-point-query run-event test

local-up:
	docker compose up -d

local-down:
	docker compose down

# DB 스키마·데모 시드 적용 (db-migration 모듈, 적용 후 종료). 서비스를 띄우기 전에 한 번 실행
migrate:
	./gradlew :db-migration:bootRun

# 회원·인증 (:8080) — JWT 발급·JWKS. 다른 서비스가 local 에서 이 JWKS 로 검증하므로 먼저 띄운다
run-user:
	./gradlew :user-service:bootRun

# 포인트 쓰기 (:8082) — 포인트 사용 + 보상 Stream 적립
run-point-command:
	./gradlew :point-command:bootRun

# 포인트 조회 (:8083) — 잔액·내역·원장 집계·/api/health
run-point-query:
	./gradlew :point-query:bootRun

# 출석·퀴즈 (:8081)
run-event:
	./gradlew :event-service:bootRun

test:
	./gradlew test
