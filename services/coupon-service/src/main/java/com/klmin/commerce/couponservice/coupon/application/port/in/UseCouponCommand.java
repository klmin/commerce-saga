package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.UUID;

/** 주문에 쿠폰 쓰기 (UseCoupon 커맨드). 값은 서비스가 원시 값으로 먼저 검사해 잘못되면 실패로 응답한다 */
public record UseCouponCommand(UUID orderId, UUID userId, UUID userCouponId, long discountAmount, long orderAmount) {
}
