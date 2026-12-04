package com.klmin.commerce.couponservice.coupon.application;

import com.klmin.commerce.couponservice.common.error.NotFoundException;

import java.util.UUID;

/** 없는 쿠폰 (404) */
public class CouponNotFoundException extends NotFoundException {

    public CouponNotFoundException(UUID couponId) {
        super("쿠폰을 찾을 수 없습니다: " + couponId);
    }
}
