package com.klmin.commerce.couponservice.coupon.application.port.out;

import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** 받은 쿠폰 저장. 사용·복원은 조건부 UPDATE (같은 쿠폰을 두 주문이 동시에 쓰지 못한다) */
public interface UserCouponPort {

    Optional<UserCoupon> findById(UUID userCouponId);

    /**
     * 새로 받은 쿠폰을 넣는다. 같은 사용자가 같은 쿠폰을 이미 받았으면 넣지 않는다(동시 요청이면 먼저 넣은 쪽의 커밋을 기다린다)
     *
     * @return 넣었으면 true
     */
    boolean insertIfAbsent(UserCoupon userCoupon);

    /** ISSUED 일 때만 USED 로 바꾸고 사용 주문을 남긴다. @return 바꿨으면 true */
    boolean markUsed(UUID userCouponId, UUID orderId, Instant now);

    /** 이 주문이 쓴(USED) 쿠폰만 ISSUED 로 되돌린다. @return 되돌렸으면 true */
    boolean markRestored(UUID userCouponId, UUID orderId);
}
