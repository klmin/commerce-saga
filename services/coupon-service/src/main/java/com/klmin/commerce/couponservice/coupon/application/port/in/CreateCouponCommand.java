package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.time.Instant;

/**
 * 관리자 쿠폰 만들기
 *
 * @param issueStartsAt null 이면 지금부터
 */
public record CreateCouponCommand(String name, long discountAmount, long minOrderAmount, int totalQuantity,
                                  Instant issueStartsAt, Instant issueEndsAt, Instant expiresAt) {
}
