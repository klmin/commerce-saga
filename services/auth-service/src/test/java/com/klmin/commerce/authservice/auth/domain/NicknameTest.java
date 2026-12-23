package com.klmin.commerce.authservice.auth.domain;

import com.klmin.commerce.authservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NicknameTest {

    @Test
    void 무작위_이름은_형용사_동물_네_자리_숫자이고_규칙에_맞는다() {
        Random random = new Random(1);
        for (int i = 0; i < 10_000; i++) {
            assertThat(Nickname.random(random).value()).matches("[가-힣]+ [가-힣]+ [0-9]{4}");
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "가", "스물한글자를넘기는닉네임은받지않습니다123", "<b>이름</b>", "줄\n바꿈"})
    void 규칙에_맞지_않으면_거부(String value) {
        assertThatThrownBy(() -> new Nickname(value)).isInstanceOf(DomainValidationException.class);
    }
}
