package com.klmin.commerce.couponservice.coupon.application.port.out;

import java.util.UUID;

/** 쿠폰 응답(coupon.reply)을 outbox 에 남긴다. 호출한 트랜잭션과 같이 커밋된다 */
public interface SendCouponReplyPort {

    void couponUsed(UUID orderId);

    void couponUseFailed(UUID orderId, String reason);

    void couponRestored(UUID orderId);
}
