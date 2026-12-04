package com.pointplatform.user.ops;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 운영 API 경로 /api/system/user/** (ADR-0024) — 로그인(JWT) 필요 (#57), 인스턴스 + DB 상태만 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class UserSystemInfoControllerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String bearer;

    @BeforeEach
    void login() throws Exception {
        String body = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s@example.com\",\"password\":\"Pass1234!\",\"name\":\"운영\"}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        bearer = "Bearer " + json.readTree(body).at("/data/accessToken").asString();
    }

    @Test
    void 로그인_없이는_401() throws Exception {
        mvc.perform(get("/api/system/user/whoami")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/system/user/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void whoami_는_응답한_서비스_이름을_보여준다() throws Exception {
        mvc.perform(get("/api/system/user/whoami").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.service").value("user-service"))
                .andExpect(jsonPath("$.data.instance").exists());
    }

    @Test
    void info_는_인스턴스와_DB_상태만_보여준다() throws Exception {
        mvc.perform(get("/api/system/user/info").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.instance.service").value("user-service"))
                .andExpect(jsonPath("$.data.database.status").value("UP"))
                .andExpect(jsonPath("$.data.rewardStream").doesNotExist());
    }
}
