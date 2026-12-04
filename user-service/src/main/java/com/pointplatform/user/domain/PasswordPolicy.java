package com.pointplatform.user.domain;

import com.pointplatform.common.error.BusinessException;

/**
 * 가입 비밀번호 규칙 (#58). 로그인에는 적용하지 않는다 — 규칙 강화 전 가입자도 로그인할 수 있게.
 * <ul>
 *   <li>공백을 제외한 ASCII(0x21~0x7E)만 — 한글 등은 bcrypt 72바이트 제한·입력 혼동 때문에 막는다</li>
 *   <li>8~64자</li>
 *   <li>대문자·소문자·숫자·특수문자 각 1자 이상</li>
 * </ul>
 * 어긴 조건마다 다른 에러 코드를 준다 (프론트 features/auth/model/validation.ts 와 같은 순서).
 */
public final class PasswordPolicy {
    private PasswordPolicy() {}

    static final int MIN_LENGTH = 8;
    static final int MAX_LENGTH = 64;

    public static void validate(String password) {
        if (password == null || !password.chars().allMatch(c -> c >= 0x21 && c <= 0x7E)) {
            throw new BusinessException(UserErrorCode.PASSWORD_INVALID_CHARACTER);
        }
        if (password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            throw new BusinessException(UserErrorCode.PASSWORD_LENGTH);
        }
        if (password.chars().noneMatch(c -> c >= 'A' && c <= 'Z')) {
            throw new BusinessException(UserErrorCode.PASSWORD_MISSING_UPPERCASE);
        }
        if (password.chars().noneMatch(c -> c >= 'a' && c <= 'z')) {
            throw new BusinessException(UserErrorCode.PASSWORD_MISSING_LOWERCASE);
        }
        if (password.chars().noneMatch(c -> c >= '0' && c <= '9')) {
            throw new BusinessException(UserErrorCode.PASSWORD_MISSING_DIGIT);
        }
        if (password.chars().allMatch(Character::isLetterOrDigit)) {   // 이미 ASCII 만 남았으므로 나머지는 특수문자
            throw new BusinessException(UserErrorCode.PASSWORD_MISSING_SPECIAL);
        }
    }
}
