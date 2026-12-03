package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.UUID;

/** 주문 Saga 의 쿠폰 사용 단계 (ADR 0028). 쓰면 CouponUsed, 못 쓰면 CouponUseFailed 를 응답 outbox 에 남긴다 */
public interface UseCouponUseCase {

    /** @param messageId Kafka 헤더 id. 같은 메시지의 재전달은 아무것도 바꾸지 않는다 (ADR 0006) */
    void use(UUID messageId, UseCouponCommand command);
}
