package com.pointplatform.event.quiz;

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
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Date;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 판정 결과 → HTTP 상태 (api/openapi.yaml /api/events/{eventId}/answers). 오답은 422 (#56) */
@WebMvcTest(QuizController.class)
@Import({SecurityConfig.class, LoginUserArgumentResolver.class})
class QuizControllerTest {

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
    @MockitoBean QuizRewardService quizRewardService;

    @Test
    void 결과별_HTTP_상태() throws Exception {
        expect(ClaimResult.WON, 202);
        expect(ClaimResult.LOST, 200);
        expect(ClaimResult.WRONG, 422);
        expect(ClaimResult.DUPLICATE, 409);
        expect(ClaimResult.CLOSED, 410);
    }

    private void expect(ClaimResult result, int httpStatus) throws Exception {
        when(quizRewardService.submit(anyString(), anyLong(), anyString())).thenReturn(result);
        mvc.perform(post("/api/events/evt-1/answers").header("Authorization", bearer("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"x\"}"))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(result.name()));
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
