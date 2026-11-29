package com.pointplatform.event.ops;

import com.pointplatform.event.common.LoginUserArgumentResolver;
import com.pointplatform.event.common.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 운영 API 는 /api/system/event/** (ADR-0024) 로만 인증 없이 제공 — 옛 경로 /api/events/system/** 는 제거됨 */
@WebMvcTest(SystemInfoController.class)
@Import({SecurityConfig.class, LoginUserArgumentResolver.class})
class SystemInfoPathsTest {

    @DynamicPropertySource
    static void auth(DynamicPropertyRegistry registry) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(g.generateKeyPair().getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        registry.add("app.auth.public-key", () -> pem);
        registry.add("app.auth.issuer", () -> "point-core");
    }

    @Autowired MockMvc mvc;
    @MockitoBean RedisProbe redisProbe;

    @Test
    void 새_경로는_인증_없이_응답한다() throws Exception {
        when(redisProbe.check()).thenReturn(Map.of("version", "7"));
        mvc.perform(get("/api/system/event/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("event-service"));
        mvc.perform(get("/api/system/event/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.redis.status").value("UP"));
    }

    @Test
    void 옛_경로는_더_이상_없다() throws Exception {
        // 인증이 필요한 경로로 떨어진다 (공개 경로에서 빠짐) → 401
        mvc.perform(get("/api/events/system/whoami")).andExpect(status().isUnauthorized());
    }
}
