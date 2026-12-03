package com.klmin.commerce.notificationservice.restock.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 재입고 알림 신청·취소·내 신청 목록 (ADR 0026). 사용자는 늘 JWT sub 다 */
public interface RestockSubscriptionUseCase {

    /**
     * 신청한다. 같은 상품의 ACTIVE 신청이 이미 있으면 그것을 돌려준다(멱등, {@code created=false}).
     *
     * @throws com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException
     *         이미 살 수 있는 상품이거나 ACTIVE 신청이 상한에 닿았을 때
     */
    SubscribeResult subscribe(UUID userId, UUID productId);

    /** 내 ACTIVE 신청을 취소한다. 없어도 된다(멱등) */
    void cancel(UUID userId, UUID productId);

    /** 내 ACTIVE 신청 (최근 신청부터) */
    List<Subscription> mySubscriptions(UUID userId);

    record SubscribeResult(Subscription subscription, boolean created) {
    }

    record Subscription(UUID productId, Instant createdAt) {
    }
}
