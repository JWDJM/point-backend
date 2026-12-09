package com.pointplatform.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * bcrypt(비밀번호 해시)는 트랜잭션 밖에서 돌아야 한다.
 * 트랜잭션 안이면 bcrypt 동안 DB 커넥션을 쥐고 있어서, 부하 때 커넥션 풀(Hikari)이 바닥난다
 * (2026-12-09 prod 부하 테스트: 커넥션 1개를 1~2초씩 쥐어 60개가 모두 묶임).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BcryptOutsideTransactionTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    /** bcrypt 가 불린 순간에 트랜잭션이 열려 있었는지 기록 */
    static final List<Boolean> TX_ACTIVE_DURING_BCRYPT = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class RecordingEncoderConfig {
        @Bean
        @Primary
        PasswordEncoder recordingPasswordEncoder() {
            PasswordEncoder real = PasswordEncoderFactories.createDelegatingPasswordEncoder();
            return new PasswordEncoder() {
                @Override
                public String encode(CharSequence raw) {
                    TX_ACTIVE_DURING_BCRYPT.add(TransactionSynchronizationManager.isActualTransactionActive());
                    return real.encode(raw);
                }

                @Override
                public boolean matches(CharSequence raw, String encoded) {
                    TX_ACTIVE_DURING_BCRYPT.add(TransactionSynchronizationManager.isActualTransactionActive());
                    return real.matches(raw, encoded);
                }
            };
        }
    }

    @Autowired MockMvc mvc;

    @BeforeEach
    void clear() {
        TX_ACTIVE_DURING_BCRYPT.clear();
    }

    @Test
    void 가입할_때_bcrypt_는_트랜잭션_밖에서_돈다() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"tx.signup@example.com","password":"Passw0rd!","name":"tx"}"""))
                .andExpect(status().isCreated());

        assertThat(TX_ACTIVE_DURING_BCRYPT).isNotEmpty().containsOnly(false);
    }

    @Test
    void 로그인할_때_bcrypt_는_트랜잭션_밖에서_돈다() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"tx.login@example.com","password":"Passw0rd!","name":"tx"}"""))
                .andExpect(status().isCreated());
        TX_ACTIVE_DURING_BCRYPT.clear();

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"tx.login@example.com","password":"Passw0rd!"}"""))
                .andExpect(status().isOk());

        assertThat(TX_ACTIVE_DURING_BCRYPT).isNotEmpty().containsOnly(false);
    }

    @Test
    void 없는_계정이어도_bcrypt_는_트랜잭션_밖에서_돈다() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nobody@example.com","password":"Passw0rd!"}"""))
                .andExpect(status().isUnauthorized());

        assertThat(TX_ACTIVE_DURING_BCRYPT).isNotEmpty().containsOnly(false);
    }
}
