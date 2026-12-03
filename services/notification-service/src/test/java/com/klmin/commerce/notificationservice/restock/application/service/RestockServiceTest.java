package com.klmin.commerce.notificationservice.restock.application.service;

import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException.Reason;
import com.klmin.commerce.notificationservice.restock.application.port.out.ProductAvailabilityPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockNotificationPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockSubscriptionPort;
import com.klmin.commerce.notificationservice.restock.domain.ProductAvailability;
import com.klmin.commerce.notificationservice.restock.domain.RestockSubscription;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 재입고 알림 규칙 (ADR 0026): 사용자·상품당 하나, 살 수 있으면 거절, 상한, 살 수 있음이 되면 한 번 알림 */
class RestockServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    private static final UUID U1 = UUID.fromString("01900000-0000-7000-8001-000000000001");
    private static final UUID U2 = UUID.fromString("01900000-0000-7000-8001-000000000002");
    private static final UUID P1 = UUID.fromString("01900000-0000-7000-8000-000000000005");
    private static final UUID P2 = UUID.fromString("01900000-0000-7000-8000-000000000004");

    private final InMemory store = new InMemory();
    private final RestockService service = new RestockService(store, store, store, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void subscribe_isIdempotentPerUserAndProduct() {
        assertThat(service.subscribe(U1, P1).created()).isTrue();
        assertThat(service.subscribe(U1, P1).created()).isFalse();
        assertThat(service.subscribe(U2, P1).created()).isTrue();

        assertThat(store.subscriptions.values()).filteredOn(RestockSubscription::isActive).hasSize(2);
        assertThat(service.mySubscriptions(U1)).extracting(s -> s.productId()).containsExactly(P1);
    }

    // 이미 살 수 있는 상품은 신청을 받지 않는다. 이벤트를 받기 전의 상품은 품절로 보고 받는다
    @Test
    void subscribe_alreadyInStock_isRejected() {
        service.apply(P1, true, 1);

        assertThatThrownBy(() -> service.subscribe(U1, P1))
                .isInstanceOfSatisfying(RestockSubscriptionRejectedException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.ALREADY_IN_STOCK));
        assertThat(service.subscribe(U1, P2).created()).isTrue();
    }

    @Test
    void subscribe_overLimit_isRejected() {
        for (int i = 0; i < RestockSubscription.MAX_ACTIVE_PER_USER; i++) {
            service.subscribe(U1, UUID.randomUUID());
        }

        assertThatThrownBy(() -> service.subscribe(U1, P1))
                .isInstanceOfSatisfying(RestockSubscriptionRejectedException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.TOO_MANY));
    }

    // 살 수 있음이 되면 ACTIVE 신청자 모두에게 한 번. 같은 이벤트가 다시 와도, 옛 이벤트가 와도 다시 알리지 않는다
    @Test
    void inStock_notifiesActiveSubscribersOnce() {
        service.subscribe(U1, P1);
        service.subscribe(U2, P1);
        service.subscribe(U1, P2);

        assertThat(service.apply(P1, true, 3)).isTrue();
        assertThat(service.apply(P1, true, 3)).isFalse();
        assertThat(service.apply(P1, true, 2)).isFalse();

        assertThat(store.notifications).extracting(s -> s.userId()).containsExactlyInAnyOrder(U1, U2);
        assertThat(store.notifications).allMatch(s -> s.productId().equals(P1));
        assertThat(service.mySubscriptions(U1)).extracting(s -> s.productId()).containsExactly(P2);
    }

    // 품절 전환은 읽기 모델만 바꾸고, 알림을 받은 신청은 끝났으므로 다시 품절 → 재입고여도 새 신청만 알린다
    @Test
    void soldOutThenInStockAgain_notifiesOnlyNewSubscriptions() {
        service.subscribe(U1, P1);
        service.apply(P1, true, 1);
        service.apply(P1, false, 2);
        assertThat(store.notifications).hasSize(1);

        service.subscribe(U2, P1);
        service.apply(P1, true, 3);

        assertThat(store.notifications).extracting(s -> s.userId()).containsExactly(U1, U2);
    }

    @Test
    void cancel_stopsNotification_andIsIdempotent() {
        service.subscribe(U1, P1);
        service.cancel(U1, P1);
        service.cancel(U1, P1);

        service.apply(P1, true, 1);

        assertThat(store.notifications).isEmpty();
        assertThat(service.mySubscriptions(U1)).isEmpty();
    }

    /** 세 포트를 한 곳에서 흉내 낸다 (락은 단위 테스트에서 의미가 없어 통합 테스트가 본다) */
    static final class InMemory implements ProductAvailabilityPort, RestockSubscriptionPort, RestockNotificationPort {

        final Map<UUID, ProductAvailability> availability = new HashMap<>();
        final Map<UUID, RestockSubscription> subscriptions = new LinkedHashMap<>();
        final List<RestockSubscription> notifications = new ArrayList<>();

        @Override
        public ProductAvailability lockOrCreate(UUID productId, Instant now) {
            ProductAvailability a = availability.computeIfAbsent(productId, ProductAvailability::unknown);
            return ProductAvailability.restore(productId, a.inStock(), a.version());
        }

        @Override
        public void save(ProductAvailability a, Instant now) {
            availability.put(a.productId(), ProductAvailability.restore(a.productId(), a.inStock(), a.version()));
        }

        @Override
        public void lockUser(UUID userId) {
        }

        @Override
        public Optional<RestockSubscription> findActive(UUID userId, UUID productId) {
            return subscriptions.values().stream()
                    .filter(s -> s.isActive() && s.userId().equals(userId) && s.productId().equals(productId))
                    .findFirst();
        }

        @Override
        public int countActive(UUID userId) {
            return (int) subscriptions.values().stream().filter(s -> s.isActive() && s.userId().equals(userId)).count();
        }

        @Override
        public void insert(RestockSubscription s) {
            subscriptions.put(s.id(), s);
        }

        @Override
        public boolean cancelActive(UUID userId, UUID productId, Instant now) {
            return findActive(userId, productId).map(s -> {
                subscriptions.put(s.id(), RestockSubscription.restore(s.id(), s.userId(), s.productId(),
                        RestockSubscription.Status.CANCELLED, s.createdAt()));
                return true;
            }).orElse(false);
        }

        @Override
        public List<RestockSubscription> markActiveNotified(UUID productId, Instant now) {
            List<RestockSubscription> active = subscriptions.values().stream()
                    .filter(s -> s.isActive() && s.productId().equals(productId)).toList();
            active.forEach(s -> subscriptions.put(s.id(), RestockSubscription.restore(s.id(), s.userId(),
                    s.productId(), RestockSubscription.Status.NOTIFIED, s.createdAt())));
            return active;
        }

        @Override
        public List<RestockSubscription> findActiveByUser(UUID userId) {
            return subscriptions.values().stream().filter(s -> s.isActive() && s.userId().equals(userId))
                    .sorted(Comparator.comparing(RestockSubscription::id).reversed()).toList();
        }

        @Override
        public boolean notifyRestock(RestockSubscription s) {
            notifications.add(s);
            return true;
        }
    }
}
