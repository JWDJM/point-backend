/**
 * user-service (point-infra ADR-0024) — 레이어 의존 방향은 {@code LayerRuleTest} 가 강제한다.
 * <ul>
 *   <li>api         - Controller, Request/Response DTO</li>
 *   <li>application - 유스케이스</li>
 *   <li>domain      - 엔티티, 도메인 규칙·에러 코드 (다른 레이어를 모른다)</li>
 *   <li>infra       - Repository, 외부 연동</li>
 *   <li>common      - 보안 설정, JWT 발급·JWKS</li>
 *   <li>ops         - 운영 API /api/system/user/**</li>
 * </ul>
 */
package com.pointplatform.user;
