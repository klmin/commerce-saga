package com.klmin.commerce.couponservice.coupon.domain;

/** 쿠폰을 주는 방법 (ADR 0057) */
public enum IssueMethod {
    /** 회원이 쿠폰함에서 선착순으로 받는다 */
    CLAIM,
    /** 발급 기간 안에 가입한 회원에게 자동으로 준다. 쿠폰함에서 받을 수 없다 */
    SIGNUP
}
