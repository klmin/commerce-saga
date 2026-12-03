package com.klmin.commerce.notificationservice.restock.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException.Reason;
import com.klmin.commerce.notificationservice.restock.application.port.in.ApplyStockAvailabilityUseCase;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase;
import com.klmin.commerce.notificationservice.restock.application.port.out.ProductAvailabilityPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockNotificationPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockSubscriptionPort;
import com.klmin.commerce.notificationservice.restock.domain.ProductAvailability;
import com.klmin.commerce.notificationservice.restock.domain.RestockSubscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 재입고 알림 (ADR 0026). 신청과 알림 처리는 모두 상품 행을 먼저 잠그고(ProductAvailabilityPort.lockOrCreate) 시작해
 * 같은 상품에서는 차례로 돈다. 그래서 "알림 처리가 신청 목록을 읽은 뒤 커밋 전에 들어온 신청"이 알림을 놓친 채 이미 살 수 있는
 * 상태로 남지 않는다: 늦은 신청은 살 수 있음을 보고 거절되고, 늦은 알림 처리는 그 신청까지 포함한다.
 */
@Service
class RestockService implements RestockSubscriptionUseCase, ApplyStockAvailabilityUseCase {

    private static final Logger log = LoggerFactory.getLogger(RestockService.class);

    private final ProductAvailabilityPort availabilityPort;
    private final RestockSubscriptionPort subscriptionPort;
    private final RestockNotificationPort notificationPort;
    private final Clock clock;

    RestockService(ProductAvailabilityPort availabilityPort, RestockSubscriptionPort subscriptionPort,
                   RestockNotificationPort notificationPort, Clock clock) {
        this.availabilityPort = availabilityPort;
        this.subscriptionPort = subscriptionPort;
        this.notificationPort = notificationPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public SubscribeResult subscribe(UUID userId, UUID productId) {
        Instant now = clock.instant();
        // 사용자 락(개수 상한) → 상품 락(알림 처리와 줄 서기) 순서. 알림 처리는 상품 락만 잡는다
        subscriptionPort.lockUser(userId);
        ProductAvailability availability = availabilityPort.lockOrCreate(productId, now);
        Optional<RestockSubscription> existing = subscriptionPort.findActive(userId, productId);
        if (existing.isPresent()) {
            return new SubscribeResult(view(existing.get()), false);
        }
        if (availability.inStock()) {
            throw new RestockSubscriptionRejectedException(Reason.ALREADY_IN_STOCK,
                    "이미 구매할 수 있는 상품입니다. 재입고 알림은 품절 상품에만 신청할 수 있습니다.");
        }
        if (subscriptionPort.countActive(userId) >= RestockSubscription.MAX_ACTIVE_PER_USER) {
            throw new RestockSubscriptionRejectedException(Reason.TOO_MANY,
                    "재입고 알림은 " + RestockSubscription.MAX_ACTIVE_PER_USER + "개까지 신청할 수 있습니다.");
        }
        RestockSubscription subscription = RestockSubscription.create(UuidCreator.getTimeOrderedEpoch(), userId,
                productId, now);
        subscriptionPort.insert(subscription);
        return new SubscribeResult(view(subscription), true);
    }

    @Override
    @Transactional
    public void cancel(UUID userId, UUID productId) {
        subscriptionPort.cancelActive(userId, productId, clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Subscription> mySubscriptions(UUID userId) {
        return subscriptionPort.findActiveByUser(userId).stream().map(RestockService::view).toList();
    }

    // 읽기 모델 반영 + (살 수 있음이면) 신청을 NOTIFIED 로 + 알림 = 한 트랜잭션
    @Override
    @Transactional
    public boolean apply(UUID productId, boolean inStock, long version) {
        Instant now = clock.instant();
        ProductAvailability availability = availabilityPort.lockOrCreate(productId, now);
        if (!availability.apply(inStock, version)) {
            log.info("같은·옛 재고 version 이라 건너뜀 (productId={}, version={}, stored={})", productId, version,
                    availability.version());
            return false;
        }
        availabilityPort.save(availability, now);
        if (inStock) {
            List<RestockSubscription> notified = subscriptionPort.markActiveNotified(productId, now);
            notified.forEach(notificationPort::notifyRestock);
            if (!notified.isEmpty()) {
                // 실제 발송(메일·푸시) 대신 로그. 사용자 식별자 수만 남긴다
                log.info("재입고 알림 발송: 상품 {} 신청 {}건 (version={})", productId, notified.size(), version);
            }
        }
        return true;
    }

    private static Subscription view(RestockSubscription s) {
        return new Subscription(s.productId(), s.createdAt());
    }
}
