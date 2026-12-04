package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.time.Instant;
import java.util.UUID;

/**
 * 지금 받을 수 있는(발급 기간 안) 쿠폰 (조회 DTO). 남은 수량이 0 이어도 목록에는 나온다(소진 표시)
 *
 * @param claimed 이 사용자가 이미 받았는지
 */
public record ClaimableCouponResult(UUID id, String name, long discountAmount, long minOrderAmount,
                                    int remainingQuantity, Instant issueEndsAt, Instant expiresAt,
                                    boolean claimed) {
}
