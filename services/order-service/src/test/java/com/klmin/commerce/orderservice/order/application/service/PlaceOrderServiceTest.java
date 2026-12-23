package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.CouponNotApplicableException;
import com.klmin.commerce.orderservice.order.application.IdempotencyKeyReusedException;
import com.klmin.commerce.orderservice.order.application.OrderPriceChangedException;
import com.klmin.commerce.orderservice.order.application.OutOfStockException;
import com.klmin.commerce.orderservice.order.application.port.out.CouponCheckPort;
import com.klmin.commerce.orderservice.order.application.port.out.StockCheckPort;
import com.klmin.commerce.orderservice.order.application.ProductCatalogUnavailableException;
import com.klmin.commerce.orderservice.order.application.ProductNotOrderableException;
import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaceOrderServiceTest {

    private final OrderServiceTest.InMemoryOrders orders = new OrderServiceTest.InMemoryOrders();
    private final OrderServiceTest.InMemorySagas sagas = new OrderServiceTest.InMemorySagas();
    private final OrderServiceTest.Recording sent = new OrderServiceTest.Recording();
    private final InMemoryIdempotencyKeys keys = new InMemoryIdempotencyKeys();
    private final FakeCatalog catalog = new FakeCatalog();
    private final InMemoryCart cart = new InMemoryCart();
    private final FakeStock stock = new FakeStock();
    private final FakeCoupon coupon = new FakeCoupon();
    private final PlaceOrderService service = new PlaceOrderService(
            new OrderService(orders, orders, sagas, sent, sent, new InMemoryProcessedMessages(), keys, cart,
                    new InMemorySagaOutcomes(), OrderServiceTest.CANCEL, OrderServiceTest.TIMEOUT,
                    Clock.fixed(Instant.parse("2026-11-25T00:00:00Z"), ZoneOffset.UTC)),
            catalog, stock, coupon);

    @BeforeEach
    void prices() {
        catalog.products.put(pid(10), new ProductCatalogPort.CatalogProduct(pid(10), "a", 1_000L, true));
        catalog.products.put(pid(11), new ProductCatalogPort.CatalogProduct(pid(11), "b", 500L, true));
    }

    private static PlaceOrderCommand command(String key, long price10) {
        return new PlaceOrderCommand(uid(1), List.of(
                new PlaceOrderCommand.Line(pid(10), 2, price10),
                new PlaceOrderCommand.Line(pid(11), 1, 500L)), 0L, key);
    }

    @Test
    void samePrice_placesOrderWithSnapshot() {
        PlaceOrderResult result = service.placeOrder(command(null, 1_000L));

        assertThat(result.created()).isTrue();
        assertThat(result.order().totalAmount().value()).isEqualTo(2_500L);
        assertThat(sent.log).hasSize(1);
    }

    @Test
    void fromCart_removesOrderedLinesOnly() {
        java.time.Instant t = Instant.parse("2026-11-25T00:00:00Z");
        var user = com.klmin.commerce.orderservice.order.domain.UserId.of(uid(1));
        for (UUID id : new UUID[] {pid(10), pid(11), pid(12)}) {
            cart.upsert(user, new com.klmin.commerce.orderservice.order.domain.CartItem(
                    com.klmin.commerce.orderservice.order.domain.ProductId.of(id),
                    com.klmin.commerce.orderservice.order.domain.Quantity.of(1),
                    com.klmin.commerce.orderservice.order.domain.Money.of(1), t), t);
        }

        service.placeOrder(new PlaceOrderCommand(uid(1), command(null, 1_000L).lines(), 0L, null, true));

        assertThat(cart.findByUserId(user)).extracting(i -> i.productId().value()).containsExactly(pid(12));
    }

    @Test
    void notFromCart_keepsCart_andFailedOrderKeepsCart() {
        java.time.Instant t = Instant.parse("2026-11-25T00:00:00Z");
        var user = com.klmin.commerce.orderservice.order.domain.UserId.of(uid(1));
        cart.upsert(user, new com.klmin.commerce.orderservice.order.domain.CartItem(
                com.klmin.commerce.orderservice.order.domain.ProductId.of(pid(10)),
                com.klmin.commerce.orderservice.order.domain.Quantity.of(1),
                com.klmin.commerce.orderservice.order.domain.Money.of(1), t), t);

        service.placeOrder(command(null, 1_000L));
        catalog.products.put(pid(10), new ProductCatalogPort.CatalogProduct(pid(10), "a", 1_200L, true));
        assertThatThrownBy(() -> service.placeOrder(
                new PlaceOrderCommand(uid(1), command(null, 1_000L).lines(), 0L, null, true)))
                .isInstanceOf(OrderPriceChangedException.class);

        assertThat(cart.findByUserId(user)).hasSize(1);
    }

    @Test
    void priceChanged_409_withCurrentPrices_andNoOrder() {
        catalog.products.put(pid(10), new ProductCatalogPort.CatalogProduct(pid(10), "a", 1_200L, true));

        assertThatThrownBy(() -> service.placeOrder(command("k1", 1_000L)))
                .isInstanceOfSatisfying(OrderPriceChangedException.class, e -> assertThat(e.currentPrices())
                        .containsExactly(new OrderPriceChangedException.CurrentPrice(pid(10), 1_200L),
                                new OrderPriceChangedException.CurrentPrice(pid(11), 500L)));
        assertThat(orders.store).isEmpty();
        assertThat(sent.log).isEmpty();
        // 409 는 키를 남기지 않는다 → 같은 키로 새 가격을 보내면 주문된다
        assertThat(keys.store).isEmpty();
        assertThat(service.placeOrder(command("k1", 1_200L)).created()).isTrue();
    }

    @Test
    void priceDropped_alsoConflicts() {
        catalog.products.put(pid(10), new ProductCatalogPort.CatalogProduct(pid(10), "a", 900L, true));

        assertThatThrownBy(() -> service.placeOrder(command(null, 1_000L)))
                .isInstanceOf(OrderPriceChangedException.class);
    }

    @Test
    void unknownOrStoppedProduct_422() {
        catalog.products.remove(pid(11));
        assertThatThrownBy(() -> service.placeOrder(command(null, 1_000L)))
                .isInstanceOf(ProductNotOrderableException.class).hasMessageContaining(pid(11).toString());

        catalog.products.put(pid(11), new ProductCatalogPort.CatalogProduct(pid(11), "b", 500L, false));
        assertThatThrownBy(() -> service.placeOrder(command(null, 1_000L)))
                .isInstanceOf(ProductNotOrderableException.class);
        assertThat(orders.store).isEmpty();
    }

    @Test
    void catalogDown_503_andNoOrder() {
        catalog.down = true;

        assertThatThrownBy(() -> service.placeOrder(command("k2", 1_000L)))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        assertThat(orders.store).isEmpty();
        assertThat(keys.store).isEmpty();
    }

    @Test
    void invalidLine_400_withoutCallingCatalog() {
        catalog.down = true;

        assertThatThrownBy(() -> service.placeOrder(new PlaceOrderCommand(uid(1),
                List.of(new PlaceOrderCommand.Line(pid(10), 0, 1_000L)), 0L, null)))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void replay_returnsFirstOrder_evenIfPriceChangedOrCatalogDown() {
        PlaceOrderResult first = service.placeOrder(command("k3", 1_000L));
        catalog.products.put(pid(10), new ProductCatalogPort.CatalogProduct(pid(10), "a", 2_000L, true));
        catalog.down = true;

        PlaceOrderResult again = service.placeOrder(command("k3", 1_000L));

        assertThat(again.created()).isFalse();
        assertThat(again.order().id()).isEqualTo(first.order().id());
        assertThatThrownBy(() -> service.placeOrder(command("k3", 2_000L)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    // ---- 주문 전 재고 확인 (ADR 0025) ----

    // 가용이 주문 수량보다 적은 상품이 있으면 409, 주문·키를 남기지 않는다. 응답에 모자란 상품과 지금 가용 수량
    @Test
    void insufficientStock_409_withShortages_andNoOrderOrKey() {
        stock.available = Map.of(pid(10), 1L, pid(11), 5L);

        assertThatThrownBy(() -> service.placeOrder(command("k4", 1_000L)))
                .isInstanceOfSatisfying(OutOfStockException.class, e -> assertThat(e.insufficientStock())
                        .containsExactly(new OutOfStockException.Shortage(pid(10), 2, 1)));
        assertThat(orders.store).isEmpty();
        assertThat(keys.store).isEmpty();
        assertThat(sent.log).isEmpty();
        // 재고가 들어오면 같은 키로 다시 보낼 수 있다
        stock.available = Map.of(pid(10), 2L, pid(11), 5L);
        assertThat(service.placeOrder(command("k4", 1_000L)).created()).isTrue();
    }

    // 확인할 수 없으면(타임아웃·오류·회로 열림 → empty) 주문을 받아 Saga 재고 예약에 맡긴다 (fail-open)
    @Test
    void stockCheckUnavailable_placesOrder_andLeavesItToSaga() {
        stock.available = null;

        assertThat(service.placeOrder(command(null, 1_000L)).created()).isTrue();
        assertThat(sent.log).hasSize(1);
    }

    // 가격이 다르면 재고를 묻기 전에 409 (가격 확인이 먼저)
    @Test
    void priceChanged_isCheckedBeforeStock() {
        stock.available = Map.of();

        assertThatThrownBy(() -> service.placeOrder(command(null, 900L)))
                .isInstanceOf(OrderPriceChangedException.class);
        assertThat(stock.calls).isZero();
    }

    // 같은 키 요청 둘이 겹침: 뒤 요청의 재고 확인 사이에 앞 요청이 커밋되고 재고를 가져갔다.
    // 뒤 요청은 409 가 아니라 앞 요청이 만든 주문을 돌려받는다 (주문은 하나)
    @Test
    void sameKeyCommittedDuringStockCheck_returnsThatOrder_not409() {
        stock.available = Map.of(pid(10), 2L, pid(11), 1L);
        PlaceOrderResult[] first = new PlaceOrderResult[1];
        stock.onNextCall = () -> {
            first[0] = service.placeOrder(command("k5", 1_000L));   // 앞 요청 (그 시점엔 재고 있음)
            stock.available = Map.of(pid(10), 0L, pid(11), 0L);     // Saga 가 예약해 가용 0
        };

        PlaceOrderResult again = service.placeOrder(command("k5", 1_000L));

        assertThat(again.created()).isFalse();
        assertThat(again.order().id()).isEqualTo(first[0].order().id());
        assertThat(orders.store).hasSize(1);
    }

    // ---- 주문 전 쿠폰 확인 (ADR 0030) ----

    private static final UUID USER_COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    private static PlaceOrderCommand couponCommand(String key, long discount) {
        return new PlaceOrderCommand(uid(1), command(key, 1_000L).lines(), 0L, key, false, USER_COUPON, discount);
    }

    // 쓸 수 없는 쿠폰이면 409, 주문·키를 남기지 않는다. 묻는 값은 주문 총액(서버 가격 기준)과 실린 할인액
    @Test
    void couponNotUsable_409_withReason_andNoOrderOrKey() {
        coupon.result = new CouponCheckPort.CouponCheck(false, "DISCOUNT_MISMATCH");

        assertThatThrownBy(() -> service.placeOrder(couponCommand("k6", 2_000L)))
                .isInstanceOfSatisfying(CouponNotApplicableException.class, e -> {
                    assertThat(e.reason()).isEqualTo("DISCOUNT_MISMATCH");
                    assertThat(e.properties()).containsEntry("couponRejection", "DISCOUNT_MISMATCH");
                });
        assertThat(coupon.asked).containsExactly(uid(1) + " " + USER_COUPON + " 2000 2500");
        assertThat(orders.store).isEmpty();
        assertThat(keys.store).isEmpty();
        assertThat(sent.log).isEmpty();
        // 화면이 쿠폰을 다시 고르면 같은 키로 다시 보낼 수 있다
        coupon.result = new CouponCheckPort.CouponCheck(true, null);
        assertThat(service.placeOrder(couponCommand("k6", 2_000L)).created()).isTrue();
    }

    // 확인할 수 없으면(empty) 주문을 받아 Saga 쿠폰 단계에 맡긴다 (fail-open). 쿠폰이 없거나 할인액이 0 이하면 묻지 않는다
    @Test
    void couponCheckUnavailable_placesOrder_andNoCouponNoCall() {
        coupon.result = null;
        assertThat(service.placeOrder(couponCommand(null, 2_000L)).created()).isTrue();

        coupon.asked.clear();
        service.placeOrder(command(null, 1_000L));
        assertThatThrownBy(() -> service.placeOrder(couponCommand(null, 0L)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(coupon.asked).isEmpty();
    }

    // 재고가 모자라면 쿠폰을 묻기 전에 409 (가격 → 재고 → 쿠폰)
    @Test
    void stockShortage_isCheckedBeforeCoupon() {
        stock.available = Map.of(pid(10), 0L, pid(11), 5L);

        assertThatThrownBy(() -> service.placeOrder(couponCommand(null, 2_000L)))
                .isInstanceOf(OutOfStockException.class);
        assertThat(coupon.asked).isEmpty();
    }

    // 같은 키 요청 둘이 겹침: 뒤 요청의 쿠폰 확인 사이에 앞 요청이 커밋되고 Saga 가 쿠폰을 썼다.
    // 뒤 요청은 409(ALREADY_USED) 가 아니라 앞 요청이 만든 주문을 돌려받는다
    @Test
    void sameKeyCommittedDuringCouponCheck_returnsThatOrder_not409() {
        PlaceOrderResult[] first = new PlaceOrderResult[1];
        coupon.onNextCall = () -> {
            first[0] = service.placeOrder(couponCommand("k7", 2_000L));
            coupon.result = new CouponCheckPort.CouponCheck(false, "ALREADY_USED");
        };

        PlaceOrderResult again = service.placeOrder(couponCommand("k7", 2_000L));

        assertThat(again.created()).isFalse();
        assertThat(again.order().id()).isEqualTo(first[0].order().id());
        assertThat(orders.store).hasSize(1);
    }

    static final class FakeCoupon implements CouponCheckPort {

        CouponCheck result = new CouponCheck(true, null);
        final List<String> asked = new java.util.ArrayList<>();
        Runnable onNextCall;

        @Override
        public java.util.Optional<CouponCheck> check(UUID userId, UUID userCouponId, long discountAmount,
                                                     long orderAmount) {
            if (onNextCall != null) {
                Runnable hook = onNextCall;
                onNextCall = null;
                hook.run();
            } else {
                asked.add(userId + " " + userCouponId + " " + discountAmount + " " + orderAmount);
            }
            return java.util.Optional.ofNullable(result);
        }
    }

    static final class FakeStock implements StockCheckPort {

        Map<UUID, Long> available = Map.of();
        int calls;
        Runnable onNextCall;

        @Override
        public java.util.Optional<Map<UUID, Long>> availableQuantities(Collection<UUID> productIds) {
            calls++;
            if (onNextCall != null) {
                Runnable hook = onNextCall;
                onNextCall = null;
                hook.run();
            }
            if (available == null) {
                return java.util.Optional.empty();
            }
            Map<UUID, Long> result = new HashMap<>();
            productIds.forEach(id -> result.put(id, available.getOrDefault(id, 1_000L)));
            return java.util.Optional.of(result);
        }
    }

    static final class FakeCatalog implements ProductCatalogPort {

        final Map<UUID, CatalogProduct> products = new HashMap<>();
        boolean down;

        @Override
        public List<CatalogProduct> findByIds(Collection<UUID> productIds) {
            if (down) {
                throw new ProductCatalogUnavailableException(new RuntimeException("down"));
            }
            return productIds.stream().map(products::get).filter(Objects::nonNull).toList();
        }
    }
}
