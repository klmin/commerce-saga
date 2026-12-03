package com.klmin.commerce.contract.coupon;

import java.util.UUID;

/**
 * 커맨드(order -> coupon): 사용자의 쿠폰(userCouponId)을 이 주문에 써라 (ADR 0028).
 * discountAmount 는 화면이 계산해 주문에 실은 할인액, orderAmount 는 주문 총액(최소 주문금액 확인용).
 * 쿠폰 주인·상태·만료·할인액·최소 주문금액 중 하나라도 맞지 않으면 쓰지 않고 실패로 응답한다
 */
public record UseCoupon(UUID orderId, UUID userId, UUID userCouponId, long discountAmount, long orderAmount) {

    public static final String TYPE = "UseCoupon";
}
