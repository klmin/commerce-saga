package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.CouponNotApplicableException;
import com.klmin.commerce.orderservice.order.application.OrderPriceChangedException;
import com.klmin.commerce.orderservice.order.application.OutOfStockException;
import com.klmin.commerce.orderservice.order.application.port.out.CouponCheckPort;
import com.klmin.commerce.orderservice.order.application.port.out.StockCheckPort;
import com.klmin.commerce.orderservice.order.application.ProductNotOrderableException;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort.CatalogProduct;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 주문 생성 입구 (ADR 0016). 트랜잭션을 열지 않는다: product-service 조회를 DB 트랜잭션 밖에서 하려고.
 * <ol>
 *   <li>같은 Idempotency-Key 의 재요청이면 처음 주문을 그대로 돌려준다 (가격이 그 뒤 바뀌었어도)</li>
 *   <li>요청 줄을 도메인 규칙으로 먼저 검사한다 (잘못된 요청은 product 를 부르지 않는다)</li>
 *   <li>product 에서 지금 가격을 한 번에 받아, 없거나 판매 중지면 422, 화면 가격과 다르면 409</li>
 *   <li>inventory 에서 지금 가용 재고를 한 번에 받아, 주문 수량보다 적으면 409 (ADR 0025). 확인할 수 없으면 건너뛴다</li>
 *   <li>쿠폰을 골랐으면 coupon 에 이 주문에 쓸 수 있는지 물어, 쓸 수 없으면 409 (ADR 0030). 확인할 수 없으면 건너뛴다</li>
 *   <li>통과하면 {@link OrderService#placeOrder} (한 트랜잭션: 키 선점 + 주문 + Saga + 재고 예약 커맨드)</li>
 * </ol>
 * 확인과 저장 사이에 관리자가 가격을 바꿀 수 있다. 그 주문은 확인한 가격(사용자가 본 가격)으로 들어간다.
 * 재고도 확인과 예약 사이에 다른 주문이 가져갈 수 있다. 그때는 지금처럼 Saga 재고 예약이 실패하고 주문이 취소된다
 * (재고를 지키는 최종 관문은 예약이고, 이 확인은 빨리 거절하려는 것이다). 쿠폰도 같다: 확인 뒤 다른 주문이 먼저 쓰면
 * Saga 쿠폰 단계가 ALREADY_USED 로 실패하고 주문이 취소된다
 */
@Service
class PlaceOrderService implements PlaceOrderUseCase {

    private static final Logger log = LoggerFactory.getLogger(PlaceOrderService.class);

    private final OrderService orderService;
    private final ProductCatalogPort productCatalogPort;
    private final StockCheckPort stockCheckPort;
    private final CouponCheckPort couponCheckPort;

    PlaceOrderService(OrderService orderService, ProductCatalogPort productCatalogPort, StockCheckPort stockCheckPort,
                      CouponCheckPort couponCheckPort) {
        this.orderService = orderService;
        this.productCatalogPort = productCatalogPort;
        this.stockCheckPort = stockCheckPort;
        this.couponCheckPort = couponCheckPort;
    }

    @Override
    public PlaceOrderResult placeOrder(PlaceOrderCommand command) {
        if (command.idempotencyKey() != null) {
            Optional<PlaceOrderResult> replay = orderService.findReplay(command);
            if (replay.isPresent()) {
                return replay.get();
            }
        }
        command.lines().forEach(l -> OrderLine.of(l.productId(), l.quantity(), l.unitPrice()));
        verifyPrices(command);
        try {
            verifyStock(command);
            verifyCoupon(command);
        } catch (OutOfStockException | CouponNotApplicableException e) {
            // 같은 키의 요청이 겹치면 앞 요청이 그사이 커밋되고 Saga 가 재고를 예약(쿠폰을 사용)해, 뒤 요청의 확인이
            // 모자람(이미 사용)으로 볼 수 있다.
            // 그때는 주문이 이미 접수된 것이므로 409 가 아니라 그 주문을 돌려준다 (처음 재처리 확인 뒤에 커밋된 경우)
            if (command.idempotencyKey() != null) {
                Optional<PlaceOrderResult> replay = orderService.findReplay(command);
                if (replay.isPresent()) {
                    return replay.get();
                }
            }
            throw e;
        }
        return orderService.placeOrder(command);
    }

    // 가용이 주문 수량보다 적은 상품이 있으면 409. 확인할 수 없으면(empty) 주문을 받아 Saga 재고 예약에 맡긴다 (fail-open)
    private void verifyStock(PlaceOrderCommand command) {
        Map<UUID, Long> requested = command.lines().stream()
                .collect(Collectors.toMap(PlaceOrderCommand.Line::productId, l -> (long) l.quantity(), Long::sum,
                        LinkedHashMap::new));
        Optional<Map<UUID, Long>> available = stockCheckPort.availableQuantities(requested.keySet());
        if (available.isEmpty()) {
            return;
        }
        List<OutOfStockException.Shortage> shortages = requested.entrySet().stream()
                .filter(e -> available.get().getOrDefault(e.getKey(), 0L) < e.getValue())
                .map(e -> new OutOfStockException.Shortage(e.getKey(), e.getValue(),
                        available.get().getOrDefault(e.getKey(), 0L)))
                .toList();
        if (!shortages.isEmpty()) {
            log.info("주문 전 재고 확인에서 모자람, 409 (userId={}, shortages={})", command.userId(), shortages);
            throw new OutOfStockException(shortages);
        }
    }

    // 고른 쿠폰을 이 주문에 쓸 수 없으면 409. 확인할 수 없으면(empty) 주문을 받아 Saga 쿠폰 단계에 맡긴다 (fail-open).
    // 할인액이 0 이하면 묻지 않는다(도메인이 400 으로 거절한다)
    private void verifyCoupon(PlaceOrderCommand command) {
        if (command.userCouponId() == null || command.couponDiscount() <= 0) {
            return;
        }
        long orderAmount = command.lines().stream().mapToLong(l -> l.unitPrice() * l.quantity()).sum();
        Optional<CouponCheckPort.CouponCheck> check = couponCheckPort.check(command.userId(), command.userCouponId(),
                command.couponDiscount(), orderAmount);
        if (check.isPresent() && !check.get().usable()) {
            log.info("주문 전 쿠폰 확인에서 쓸 수 없음, 409 (userId={}, userCouponId={}, reason={})", command.userId(),
                    command.userCouponId(), check.get().reason());
            throw new CouponNotApplicableException(check.get().reason());
        }
    }

    private void verifyPrices(PlaceOrderCommand command) {
        Set<UUID> productIds = command.lines().stream()
                .map(PlaceOrderCommand.Line::productId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, CatalogProduct> current = productCatalogPort.findByIds(productIds).stream()
                .collect(Collectors.toMap(CatalogProduct::productId, Function.identity(), (a, b) -> a));

        List<UUID> notOrderable = productIds.stream()
                .filter(id -> !current.containsKey(id) || !current.get(id).onSale())
                .toList();
        if (!notOrderable.isEmpty()) {
            throw new ProductNotOrderableException(notOrderable);
        }
        boolean changed = command.lines().stream()
                .anyMatch(l -> current.get(l.productId()).price() != l.unitPrice());
        if (changed) {
            List<OrderPriceChangedException.CurrentPrice> prices = new ArrayList<>();
            productIds.forEach(id -> prices.add(new OrderPriceChangedException.CurrentPrice(id, current.get(id).price())));
            log.info("주문 가격이 화면 가격과 다름, 409 (userId={}, currentPrices={})", command.userId(), prices);
            throw new OrderPriceChangedException(prices);
        }
    }
}
