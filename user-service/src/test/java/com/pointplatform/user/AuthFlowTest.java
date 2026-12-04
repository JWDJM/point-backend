package com.pointplatform.user;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원가입 → 로그인 → 보호 API → 재발급(rotation) → 로그아웃 (실제 PostgreSQL) */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthFlowTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 가입하면_바로_로그인되고_토큰으로_내_정보를_조회한다() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"New.User@Example.COM","password":"Pass1234!","name":"새 사용자"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.user.email").value("new.user@example.com"))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/auth")))
                .andReturn();
        String token = accessToken(res);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("새 사용자"));
        // 같은 토큰으로 포인트 조회하는 흐름은 point-query 가 공개키로 검증한다 (PointQueryApiTest, ADR-0024)

        String hash = jdbc.queryForObject("""
                SELECT c.password_hash FROM users.user_credential c JOIN users.app_user u ON u.id = c.user_id
                WHERE u.email = 'new.user@example.com'""", String.class);
        assertThat(hash).startsWith("{bcrypt}").doesNotContain("Pass1234!");
    }

    @Test
    void 토큰이_없거나_위조되면_401() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/users/me").header("X-User-Id", "1"))   // 예전 임시 헤더는 더 이상 통하지 않는다
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 같은_이메일은_대소문자가_달라도_중복_가입할_수_없다() throws Exception {
        signup("dup@example.com", "Pass1234!").andExpect(status().isCreated());
        signup("DUP@example.com", "Other999!")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void 비밀번호_규칙에_맞지_않으면_조건별_코드로_400() throws Exception {   // #58
        weak("Pass 1234!", "PASSWORD_INVALID_CHARACTER");   // 공백
        weak("Pass1234!가", "PASSWORD_INVALID_CHARACTER");  // 한글
        weak("Pa1!", "PASSWORD_LENGTH");                     // 8자 미만
        weak("Pa1!" + "x".repeat(61), "PASSWORD_LENGTH");    // 65자
        weak("pass1234!", "PASSWORD_MISSING_UPPERCASE");
        weak("PASS1234!", "PASSWORD_MISSING_LOWERCASE");
        weak("Password!", "PASSWORD_MISSING_DIGIT");
        weak("Pass1234", "PASSWORD_MISSING_SPECIAL");
        signup("not-an-email", "Pass1234!").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users.app_user WHERE email LIKE 'weak%'", Integer.class)).isZero();
    }

    @Test
    void 규칙_경계값은_통과한다() throws Exception {
        signup("edge1@example.com", "Aa1!aaaa").andExpect(status().isCreated());                   // 8자
        signup("edge2@example.com", "Aa1~" + "a".repeat(60)).andExpect(status().isCreated());      // 64자
    }

    @Test
    void 로그인에는_가입_규칙을_적용하지_않는다() throws Exception {
        // 데모 계정 demo1234! 는 대문자가 없지만(규칙 강화 전 가입자와 같은 경우) 로그인된다
        login("demo1@point.local", "demo1234!").andExpect(status().isOk());
    }

    @Test
    void 비밀번호가_틀리거나_없는_계정이면_같은_오류() throws Exception {
        signup("login@example.com", "Pass1234!").andExpect(status().isCreated());
        login("login@example.com", "Wrong1234!")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login("nobody@example.com", "Pass1234!")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login("LOGIN@example.com", "Pass1234!").andExpect(status().isOk());
    }

    @Test
    void 로컬_데모_계정으로_로그인할_수_있다() throws Exception {
        MvcResult res = login("demo1@point.local", "demo1234!").andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + accessToken(res)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("demo1@point.local"));
    }

    @Test
    void refresh_token_은_한_번만_쓸_수_있고_로그아웃하면_폐기된다() throws Exception {
        MvcResult signup = signup("rotate@example.com", "Pass1234!").andExpect(status().isCreated()).andReturn();
        Cookie first = signup.getResponse().getCookie("point_refresh");
        assertThat(first).isNotNull();

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(first)
                        .header("Authorization", "Bearer expired-or-garbage"))   // 만료 토큰이 붙어 와도 재발급은 된다
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value("rotate@example.com"))
                .andReturn();
        Cookie second = refreshed.getResponse().getCookie("point_refresh");
        assertThat(second).isNotNull();
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        mvc.perform(post("/api/auth/refresh").cookie(first))   // 이미 쓴 토큰
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        mvc.perform(post("/api/auth/logout").cookie(second))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        mvc.perform(post("/api/auth/refresh").cookie(second)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized());   // 쿠키 없음
    }

    @Test
    void JWKS_로_공개키만_배포한다() throws Exception {
        mvc.perform(get("/api/auth/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].kid").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());   // 개인키 성분 없음
    }

    private org.springframework.test.web.servlet.ResultActions signup(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\",\"name\":\"테스트\"}".formatted(email, password)));
    }

    private void weak(String password, String code) throws Exception {
        signup("weak-" + code.toLowerCase() + "-" + password.length() + "@example.com", password)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private String accessToken(MvcResult res) throws Exception {
        JsonNode node = json.readTree(res.getResponse().getContentAsString());
        return node.at("/data/accessToken").asString();
    }
}
