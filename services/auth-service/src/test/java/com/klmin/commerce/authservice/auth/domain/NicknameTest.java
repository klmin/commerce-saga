package com.klmin.commerce.authservice.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.text.Normalizer;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class NicknameTest {

    @Test
    void 무작위_이름은_형용사_동물_네_자리_숫자이고_규칙에_맞는다() {
        Random random = new Random(1);
        for (int i = 0; i < 10_000; i++) {
            assertThat(Nickname.random(random).value()).matches("[가-힣]+[0-9]{4}");
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "가", "스물한글자를넘기는닉네임은받지않습니다123", "<b>이름</b>", "줄\n바꿈"})
    void 규칙에_맞지_않으면_거부(String value) {
        assertThatThrownBy(() -> new Nickname(value)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() ->
                        Nickname.chosen(value == null ? null : value.strip().replace('\n', '!')))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 직접_정한_이름은_앞뒤_공백을_지우고_풀어_쓴_한글을_합친다() {
        assertThat(Nickname.chosen("  푸른고래_7 ").value()).isEqualTo("푸른고래_7");
        assertThat(Nickname.chosen(Normalizer.normalize("고래", Normalizer.Form.NFD))
                        .value())
                .isEqualTo("고래");
    }

    @ParameterizedTest
    @ValueSource(strings = {"푸른 고래", "푸른  고래", "푸른\t고래", "푸른\u00a0고래", "푸른\u3000고래"})
    void 가운데_공백이_있는_이름은_직접_정할_수_없다(String value) {
        assertThatThrownBy(() -> Nickname.chosen(value)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 예전에_만든_공백_있는_이름은_그대로_읽는다() {
        assertThat(new Nickname("느긋한 고래 4821").value()).isEqualTo("느긋한 고래 4821");
    }

    @ParameterizedTest
    @ValueSource(strings = {"관리자", "진짜관리_자", "운영자1", "Orderly고객센터", "o_r_d_e_r_l_y"})
    void 운영자로_보이는_이름은_직접_정할_수_없다(String value) {
        assertThatThrownBy(() -> Nickname.chosen(value)).isInstanceOf(DomainValidationException.class);
    }
}
