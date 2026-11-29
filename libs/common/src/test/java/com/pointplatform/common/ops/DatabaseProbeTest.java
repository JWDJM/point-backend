package com.pointplatform.common.ops;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 운영 API 의 DB 점검 — 서비스가 무엇이든 같은 필드를 돌려준다 (user-service·point-command·point-query 공통) */
@Testcontainers
class DatabaseProbeTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    private JdbcTemplate jdbc;
    private DatabaseProbe probe;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        // db-migration 이 만드는 heartbeat 테이블과 같은 모양 (RDS pg_cron 이 갱신, ADR-0020)
        jdbc.execute("CREATE TABLE IF NOT EXISTS public.dr_heartbeat (id int PRIMARY KEY, ts timestamptz NOT NULL)");
        jdbc.execute("TRUNCATE public.dr_heartbeat");
        probe = new DatabaseProbe(jdbc);
    }

    @Test
    void 접속_노드와_Primary_여부를_보여준다() {
        Map<String, Object> d = probe.check();
        assertThat(d).containsKeys("version", "database", "serverAddress", "inRecovery", "heartbeatAt", "heartbeatLagSeconds");
        assertThat((String) d.get("version")).startsWith("16");
        assertThat(d.get("inRecovery")).isEqualTo(false);
    }

    @Test
    void heartbeat_가_없으면_지연은_null() {
        assertThat(probe.check().get("heartbeatLagSeconds")).isNull();
    }

    @Test
    void heartbeat_가_있으면_경과_시간을_초로() {
        jdbc.update("INSERT INTO public.dr_heartbeat (id, ts) VALUES (1, now() - interval '3 seconds')");
        Object lag = probe.check().get("heartbeatLagSeconds");
        assertThat(lag).isInstanceOf(Double.class);
        assertThat((Double) lag).isBetween(2.0, 30.0);
    }
}
