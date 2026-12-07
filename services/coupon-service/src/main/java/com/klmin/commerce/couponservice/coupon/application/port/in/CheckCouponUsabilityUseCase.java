package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.UUID;

/**
 * 받은 쿠폰을 이 주문에 쓸 수 있는지 미리 본다 (ADR 0030). 상태를 바꾸지 않는다. 규칙은 Saga 쿠폰 단계(UseCoupon)와 같다.
 * order-service 가 주문을 받기 전에 사용자 토큰으로 부른다. 쓸 수 있다고 답해도 최종 판단은 쿠폰 단계다(그사이 다른 주문이
 * 먼저 쓸 수 있다)
 */
public interface CheckCouponUsabilityUseCase {

    /**
     * @param userId         토큰 sub. 남의 쿠폰은 없는 쿠폰과 같게 답한다(있는지 알려 주지 않는다)
     * @param discountAmount 주문에 실을 할인액 (화면 계산, 0 보다 커야 한다)
     * @param orderAmount    주문 총액 (0 이상)
     */
    CouponUsabilityResult check(UUID userId, UUID userCouponId, long discountAmount, long orderAmount);
}
