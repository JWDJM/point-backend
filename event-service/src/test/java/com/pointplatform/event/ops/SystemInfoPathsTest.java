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

/** 운영 API 를 새 경로(/api/system/event/**, ADR-0024)와 옛 경로(/api/events/system/**) 모두 인증 없이 같은 응답으로 제공 (이행 기간) */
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
    void 새_경로와_옛_경로가_같은_응답() throws Exception {
        when(redisProbe.check()).thenReturn(Map.of("version", "7"));
        for (String base : new String[]{"/api/system/event", "/api/events/system"}) {
            mvc.perform(get(base + "/whoami"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.service").value("event-service"));
            mvc.perform(get(base + "/info"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.redis.status").value("UP"));
        }
    }
}
