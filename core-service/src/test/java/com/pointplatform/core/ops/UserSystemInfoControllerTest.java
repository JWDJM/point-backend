package com.pointplatform.core.ops;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 새 운영 API 경로 /api/system/user/** (ADR-0024) — 인증 없이, 인스턴스 + DB 상태만 */
@SpringBootTest(properties = "app.reward-stream.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class UserSystemInfoControllerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired MockMvc mvc;

    @Test
    void whoami_는_응답한_서비스_이름을_보여준다() throws Exception {
        mvc.perform(get("/api/system/user/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.service").value("core-service"))   // spring.application.name — #21 에서 user-service
                .andExpect(jsonPath("$.data.instance").exists());
    }

    @Test
    void info_는_인스턴스와_DB_상태만_보여준다() throws Exception {
        mvc.perform(get("/api/system/user/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.instance.service").value("core-service"))
                .andExpect(jsonPath("$.data.database.status").value("UP"))
                .andExpect(jsonPath("$.data.rewardStream").doesNotExist());
    }
}
