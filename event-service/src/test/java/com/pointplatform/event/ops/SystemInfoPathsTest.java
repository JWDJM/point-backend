package com.pointplatform.event.ops;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 운영 API 는 /api/system/event/** (ADR-0024), 로그인(JWT) 필요 (#57) — 옛 경로 /api/events/system/** 는 제거됨 */
@WebMvcTest(SystemInfoController.class)
@Import({SecurityConfig.class, LoginUserArgumentResolver.class})
class SystemInfoPathsTest {

    private static final KeyPair KEYS = rsa();

    @DynamicPropertySource
    static void auth(DynamicPropertyRegistry registry) {
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(KEYS.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        registry.add("app.auth.public-key", () -> pem);
        registry.add("app.auth.issuer", () -> "point-core");
    }

    @Autowired MockMvc mvc;
    @MockitoBean RedisProbe redisProbe;

    @Test
    void 로그인하면_응답한다() throws Exception {
        when(redisProbe.check()).thenReturn(Map.of("version", "7"));
        mvc.perform(get("/api/system/event/whoami").header("Authorization", bearer("1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("event-service"));
        mvc.perform(get("/api/system/event/info").header("Authorization", bearer("1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.redis.status").value("UP"));
    }

    @Test
    void 로그인_없이는_401() throws Exception {
        mvc.perform(get("/api/system/event/whoami")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/system/event/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void 옛_경로는_더_이상_없다() throws Exception {
        // 인증이 필요한 경로로 떨어진다 (공개 경로에서 빠짐) → 401
        mvc.perform(get("/api/events/system/whoami")).andExpect(status().isUnauthorized());
    }

    private static String bearer(String sub) {
        try {
            Date now = new Date();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), new JWTClaimsSet.Builder()
                    .subject(sub).issuer("point-core").issueTime(now)
                    .expirationTime(new Date(now.getTime() + 600_000)).build());
            jwt.sign(new RSASSASigner(KEYS.getPrivate()));
            return "Bearer " + jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair rsa() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
