package com.klmin.commerce.notificationservice.restock.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductAvailabilityTest {

    private static final UUID P = UUID.fromString("01900000-0000-7000-8000-000000000005");

    @Test
    void unknown_isSoldOutAtVersionZero() {
        ProductAvailability a = ProductAvailability.unknown(P);

        assertThat(a.inStock()).isFalse();
        assertThat(a.version()).isZero();
    }

    // 큰 version 만 반영한다. 같은·옛 version 은 건너뛴다 (재전달·처음 알림 다시 보내기·순서 뒤바뀜)
    @Test
    void appliesOnlyNewerVersions() {
        ProductAvailability a = ProductAvailability.unknown(P);

        assertThat(a.apply(true, 2)).isTrue();
        assertThat(a.apply(true, 2)).isFalse();
        assertThat(a.apply(false, 1)).isFalse();
        assertThat(a.inStock()).isTrue();
        assertThat(a.apply(false, 3)).isTrue();
        assertThat(a.inStock()).isFalse();
        assertThat(a.version()).isEqualTo(3);
    }

    @Test
    void eventVersionMustBePositive() {
        assertThatThrownBy(() -> ProductAvailability.unknown(P).apply(true, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
