package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.UUID;

/** 보상: 주문에 쓴 쿠폰을 돌려준다. 여러 번 와도, 쓰기 전에 와도 안전하고 항상 CouponRestored 를 응답한다 */
public interface RestoreCouponUseCase {

    /** @param messageId Kafka 헤더 id. 같은 메시지의 재전달은 아무것도 바꾸지 않는다 (ADR 0006) */
    void restore(UUID messageId, UUID orderId);
}
