package com.pointplatform.event.quiz;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 퀴즈 정답 정규화 (#56). 이벤트 생성 때 저장하는 정답과 제출한 답에 같은 규칙을 적용하고,
 * claim_reward.lua 는 정규화된 문자열끼리 그대로 비교한다.
 * 규칙: NFKC(전각·호환 문자 통일) → 모든 공백 제거 → 소문자. 예) " Pilot  Light " = "pilotlight"
 */
final class QuizAnswers {
    private QuizAnswers() {}

    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    static String normalize(String answer) {
        if (answer == null) {
            return "";
        }
        String nfkc = Normalizer.normalize(answer, Normalizer.Form.NFKC);
        return WHITESPACE.matcher(nfkc).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
