package com.pointplatform.user.domain;

import com.pointplatform.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** user 도메인 에러 코드 (회원가입·로그인·토큰 재발급) */
public enum UserErrorCode implements ErrorCode {
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요."),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 가입된 이메일입니다."),
    // 가입 비밀번호 규칙 (PasswordPolicy, #58) — 어긴 조건마다 다른 코드
    PASSWORD_INVALID_CHARACTER(HttpStatus.BAD_REQUEST, "비밀번호는 공백·한글 없이 영문 키보드 문자로 입력해 주세요."),
    PASSWORD_LENGTH(HttpStatus.BAD_REQUEST, "비밀번호는 8~64자로 입력해 주세요."),
    PASSWORD_MISSING_UPPERCASE(HttpStatus.BAD_REQUEST, "비밀번호에 대문자를 1자 이상 넣어 주세요."),
    PASSWORD_MISSING_LOWERCASE(HttpStatus.BAD_REQUEST, "비밀번호에 소문자를 1자 이상 넣어 주세요."),
    PASSWORD_MISSING_DIGIT(HttpStatus.BAD_REQUEST, "비밀번호에 숫자를 1자 이상 넣어 주세요."),
    PASSWORD_MISSING_SPECIAL(HttpStatus.BAD_REQUEST, "비밀번호에 특수문자를 1자 이상 넣어 주세요.");

    private final HttpStatus status;
    private final String message;

    UserErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override public HttpStatus status() { return status; }
    @Override public String message() { return message; }
}
