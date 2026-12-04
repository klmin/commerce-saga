package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.time.Instant;
import java.util.UUID;

/**
 * 내가 받은 쿠폰 한 장 (조회 DTO). status 는 ISSUED / USED. 만료 여부는 expiresAt 으로 화면이 가린다
 *
 * @param id       받은 쿠폰 id (주문 요청의 userCouponId)
 * @param couponId 쿠폰 정의 id
 */
public record MyCouponResult(UUID id, UUID couponId, String name, long discountAmount, long minOrderAmount,
                             Instant expiresAt, String status, UUID usedOrderId, Instant issuedAt, Instant usedAt) {
}
