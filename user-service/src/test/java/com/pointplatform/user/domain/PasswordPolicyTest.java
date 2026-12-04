package com.pointplatform.user.domain;

import com.pointplatform.common.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 가입 비밀번호 규칙 (#58): 대·소문자·숫자·특수문자 각 1자 이상, 8~64자, 공백 제외 ASCII */
class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"Pass1234!", "Aa1!aaaa", "Zz9~zzzzzzzz", "A1b\"c'd`e"})
    void 통과(String password) {
        assertThatCode(() -> PasswordPolicy.validate(password)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Pass 1234!      | PASSWORD_INVALID_CHARACTER",
            "Pass1234!가     | PASSWORD_INVALID_CHARACTER",
            "Aa1!aaa         | PASSWORD_LENGTH",
            "pass1234!       | PASSWORD_MISSING_UPPERCASE",
            "PASS1234!       | PASSWORD_MISSING_LOWERCASE",
            "Password!       | PASSWORD_MISSING_DIGIT",
            "Pass1234        | PASSWORD_MISSING_SPECIAL"})
    void 조건별_거부(String password, UserErrorCode expected) {
        assertThatThrownBy(() -> PasswordPolicy.validate(password))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    @Test
    void 길이_경계_64자는_통과_65자는_거부() {
        assertThatCode(() -> PasswordPolicy.validate("Aa1[" + "b".repeat(60))).doesNotThrowAnyException();
        assertThatThrownBy(() -> PasswordPolicy.validate("Aa1!" + "a".repeat(61)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(UserErrorCode.PASSWORD_LENGTH));
    }
}
