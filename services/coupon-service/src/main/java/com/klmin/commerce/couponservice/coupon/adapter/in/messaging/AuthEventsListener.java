package com.klmin.commerce.couponservice.coupon.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.auth.UserRegistered;
import com.klmin.commerce.couponservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.couponservice.coupon.application.port.in.IssueSignupCouponsUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * auth.events 소비 (UserRegistered → 신규가입 쿠폰, ADR 0057). 이벤트 토픽이라 관심 없는 타입은 건너뛴다.
 * type 헤더가 없거나, 본문·id 헤더·필수 값이 이상하면 재시도해도 같으므로 DLT (KafkaErrorHandlingConfig)
 */
@Component
class AuthEventsListener {

    private static final Logger log = LoggerFactory.getLogger(AuthEventsListener.class);

    private final IssueSignupCouponsUseCase signupCoupons;
    private final JsonMapper json;

    AuthEventsListener(IssueSignupCouponsUseCase signupCoupons, JsonMapper json) {
        this.signupCoupons = signupCoupons;
        this.json = json;
    }

    @KafkaListener(topics = Topics.AUTH_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        String type = Messages.type(record);
        if (type == null || type.isBlank()) {
            throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
        }
        if (!UserRegistered.TYPE.equals(type)) {
            log.debug("관심 없는 auth 이벤트 건너뜀: {} ({})", type, Messages.describe(record));
            return;
        }
        UserRegistered event = Messages.read(json, record, UserRegistered.class);
        if (event.userId() == null || event.registeredAt() == null) {
            throw new NonRetryableMessageException("userId or registeredAt missing: " + Messages.describe(record));
        }
        signupCoupons.issue(Messages.messageId(record), event.userId(), event.registeredAt());
    }
}
