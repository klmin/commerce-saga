package com.klmin.commerce.searchservice.product.domain;

/**
 * 별점순에 쓰는 점수 (ADR 0054). 평균에 "보통 점수로 준 평가 몇 개"를 미리 더한 값(베이지안 평균)이라, 평가가 적으면 보통 점수에
 * 가깝고 많아질수록 진짜 평균에 가까워진다. 평가 1개의 5.0 이 100개의 4.8 보다 위로 가지 않는다. 화면에는 보이지 않는다
 */
public final class RatingScore {

    /** 미리 더해 두는 평가 수와 그 점수. 바꾸면 색인을 비우고 scripts/resend-product-ratings.sh 로 다시 채운다 */
    private static final double PRIOR_RATINGS = 10;

    private static final double PRIOR_AVERAGE = 3.5;

    private RatingScore() {}

    /** @return 평가가 없으면 null (별점순에서 맨 뒤) */
    public static Double of(long ratings, long ratingSum) {
        return ratings == 0 ? null : (PRIOR_AVERAGE * PRIOR_RATINGS + ratingSum) / (PRIOR_RATINGS + ratings);
    }
}
