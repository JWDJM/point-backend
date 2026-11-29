package com.pointplatform.user;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 회원·인증 서비스 (point-infra ADR-0024): 회원가입·로그인·토큰 재발급·로그아웃, JWT(RS256) 발급, JWKS 공개, 내 정보.
 * 포인트는 point-command(쓰기)·point-query(조회)가, 이벤트는 event-service 가 맡는다. 다른 서비스는 JWT 를 공개키로 자체 검증한다.
 */
@SpringBootApplication
public class UserServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(UserServiceApplication.class, args);
    }
}
