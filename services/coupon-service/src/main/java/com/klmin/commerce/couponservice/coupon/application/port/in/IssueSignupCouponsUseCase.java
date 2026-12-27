package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.time.Instant;
import java.util.UUID;

/** 가입한 회원에게 신규가입 쿠폰을 준다 (ADR 0057). 몇 번 불러도 쿠폰마다 한 장이다 */
public interface IssueSignupCouponsUseCase {

    /**
     * @param messageId    Kafka 헤더 id. 같은 메시지의 재전달은 아무것도 바꾸지 않는다 (ADR 0006)
     * @param registeredAt 가입 시각. 이때 발급 기간이던 쿠폰만 준다
     */
    void issue(UUID messageId, UUID userId, Instant registeredAt);
}
