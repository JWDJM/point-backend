package com.pointplatform.common.ops;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PostgreSQL 접속 확인 + 인프라 검증용 정보.
 * - serverAddress : 실제로 붙은 DB 노드 (RDS Primary / Cloud SQL 구분)
 * - inRecovery    : true 면 읽기 전용 복제본 (DR 승격 전 Cloud SQL 은 true, 승격 후 false)
 * - heartbeatLagSeconds : public.dr_heartbeat 갱신 후 경과 시간.
 *     RDS pg_cron 이 1초마다 갱신하고 논리 복제로 넘어오므로 (ADR-0020) DR 쪽에서 이 값 ≈ 복제 지연(RPO). 로컬은 갱신 주체가 없어 계속 커진다.
 * 표준 PostgreSQL 함수만 사용한다 (RDS / Cloud SQL 공통).
 *
 * DB 를 쓰는 서비스(user-service·point-command·point-query)가 운영 API 컨트롤러에서 {@code @Import(DatabaseProbe.class)} 로 빈 등록한다.
 * 자동 설정으로 두지 않는 이유: DB 를 쓰지 않는 event-service 에 JDBC 의존을 강요하지 않으려고 (libs/common 은 JDBC 를 compileOnly 로만 안다).
 */
public class DatabaseProbe {

    private final JdbcTemplate jdbc;

    public DatabaseProbe(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> check() {
        return jdbc.queryForObject("""
                SELECT current_setting('server_version')  AS version,
                       current_database()                 AS database,
                       host(inet_server_addr())           AS server_address,
                       pg_is_in_recovery()                AS in_recovery,
                       hb.ts                              AS heartbeat_at,
                       EXTRACT(EPOCH FROM (now() - hb.ts)) AS heartbeat_lag
                FROM (SELECT 1) AS one
                LEFT JOIN public.dr_heartbeat hb ON hb.id = 1
                """, (rs, i) -> {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("version", rs.getString("version"));
            d.put("database", rs.getString("database"));
            d.put("serverAddress", rs.getString("server_address"));
            d.put("inRecovery", rs.getBoolean("in_recovery"));
            d.put("heartbeatAt", rs.getObject("heartbeat_at", OffsetDateTime.class));
            BigDecimal lag = rs.getBigDecimal("heartbeat_lag");
            d.put("heartbeatLagSeconds", lag == null ? null : lag.doubleValue());
            return d;
        });
    }
}
