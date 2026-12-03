package com.klmin.commerce.couponservice.coupon.domain;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CouponTest {

    static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    static final Instant END = NOW.plus(Duration.ofDays(7));
    static final Instant EXPIRES = NOW.plus(Duration.ofDays(30));

    private static Coupon create(String name, long discount, long minOrder, int quantity, Instant starts,
                                 Instant ends, Instant expires) {
        return Coupon.create(UUID.randomUUID(), name, discount, minOrder, quantity, starts, ends, expires, NOW);
    }

    @Test
    void create_startsNowWhenNoStart_andTrimsName() {
        Coupon coupon = create("  3천원 할인 ", 3_000, 10_000, 100, null, END, EXPIRES);

        assertThat(coupon.name()).isEqualTo("3천원 할인");
        assertThat(coupon.issueStartsAt()).isEqualTo(NOW);
        assertThat(coupon.isInIssuePeriod(NOW)).isTrue();
        assertThat(coupon.isInIssuePeriod(END)).as("발급 끝은 포함하지 않는다").isFalse();
        assertThat(coupon.isExpired(EXPIRES.minusSeconds(1))).isFalse();
        assertThat(coupon.isExpired(EXPIRES)).isTrue();
    }

    @Test
    void create_rejectsInvalidValues() {
        assertThatThrownBy(() -> create(" ", 3_000, 0, 1, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("x".repeat(101), 3_000, 0, 1, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 0, 0, 1, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, -1, 1, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 0, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 1_000_001, null, END, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 1, END, END, EXPIRES))
                .as("발급 시작 = 끝").isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 1, null, EXPIRES.plusSeconds(1), EXPIRES))
                .as("발급 끝이 만료 뒤").isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 1, NOW.minusSeconds(20), NOW.minusSeconds(10), EXPIRES))
                .as("발급 끝이 이미 지남").isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> create("a", 1, 0, 1, null, null, EXPIRES))
                .isInstanceOf(DomainValidationException.class);
    }
}
