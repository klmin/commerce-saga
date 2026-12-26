package com.klmin.commerce.searchservice.product.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RatingScoreTest {

    @Test
    void 평가_하나의_만점은_평가가_많은_높은_평점보다_낮다() {
        assertThat(RatingScore.of(1, 5)).isLessThan(RatingScore.of(100, 480));
        assertThat(RatingScore.of(1, 1)).isGreaterThan(RatingScore.of(100, 100));
    }

    @Test
    void 평균이_같으면_평가가_많은_쪽이_높다() {
        assertThat(RatingScore.of(50, 225)).isGreaterThan(RatingScore.of(5, 23));
    }

    @Test
    void 평가가_없으면_점수도_없다() {
        assertThat(RatingScore.of(0, 0)).isNull();
    }
}
