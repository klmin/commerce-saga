package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.out.LoadOrderPort;
import com.klmin.commerce.orderservice.order.application.port.out.SaveOrderPort;
import com.klmin.commerce.orderservice.order.domain.Money;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 주문 애그리거트 저장: orders + order_lines + order_cancellations (ADR 0024) */
@Component
class OrderPersistenceAdapter implements LoadOrderPort, SaveOrderPort {

    private final OrderJpaRepository repository;
    private final OrderCancellationJpaRepository cancellationRepository;

    OrderPersistenceAdapter(OrderJpaRepository repository, OrderCancellationJpaRepository cancellationRepository) {
        this.repository = repository;
        this.cancellationRepository = cancellationRepository;
    }

    @Override
    public void insert(Order order) {
        repository.save(toEntity(order));
        order.cancellations().forEach(c -> cancellationRepository.save(new OrderCancellationJpaEntity(order.id(), c)));
    }

    // 영속 상태 엔티티에 값만 옮긴다. 커밋 때 더티 체킹으로 UPDATE (같은 트랜잭션에서 조회했으면 1차 캐시에서 나온다).
    // 취소 건은 새로 생긴 것만 넣고, 있던 것은 상태·완료 시각만 바꾼다
    @Override
    public void update(Order order) {
        OrderJpaEntity entity = repository.findById(order.id())
                .orElseThrow(() -> new IllegalStateException("order not found: " + order.id()));
        entity.changeStatus(order.status(), order.cancelReason(), order.cancelRequestedAt(), order.completedAt(),
                order.updatedAt());
        Map<UUID, OrderCancellationJpaEntity> saved = cancellationRepository
                .findByOrderIdOrderByCreatedAtAscIdAsc(order.id()).stream()
                .collect(Collectors.toMap(OrderCancellationJpaEntity::getId, Function.identity()));
        for (OrderCancellation c : order.cancellations()) {
            OrderCancellationJpaEntity existing = saved.get(c.id());
            if (existing == null) {
                cancellationRepository.save(new OrderCancellationJpaEntity(order.id(), c));
            } else {
                existing.change(c);
            }
        }
        entity.changeLineCancellations(order.lines().stream().map(OrderLine::cancellationId).toList());
    }

    @Override
    public Optional<Order> findById(UUID orderId) {
        return repository.findById(orderId).map(this::toDomain);
    }

    private static OrderJpaEntity toEntity(Order order) {
        return new OrderJpaEntity(order.id(), order.userId().value(), order.status(), order.totalAmount().value(),
                order.pointAmount().value(), order.userCouponId(), order.couponDiscount().value(),
                order.cancelReason(), order.createdAt(), order.updatedAt(),
                order.lines().stream()
                        .map(l -> new OrderLineEmbeddable(l.productId().value(), l.quantity().value(),
                                l.unitPrice().value(), l.discountShare().value(), l.cancellationId()))
                        .toList());
    }

    private Order toDomain(OrderJpaEntity entity) {
        return Order.restore(entity.getId(), UserId.of(entity.getUserId()),
                entity.getLines().stream()
                        .map(l -> OrderLine.of(l.getProductId(), l.getQuantity(), l.getUnitPrice(),
                                l.getDiscountShare(), l.getCancellationId()))
                        .toList(),
                Points.of(entity.getPointAmount()), entity.getUserCouponId(), Money.of(entity.getCouponDiscount()),
                entity.getStatus(), entity.getCancelReason(),
                entity.getCancelRequestedAt(), entity.getCompletedAt(),
                cancellationRepository.findByOrderIdOrderByCreatedAtAscIdAsc(entity.getId()).stream()
                        .map(c -> new OrderCancellation(c.getId(), Money.of(c.getRefundAmount()),
                                Points.of(c.getRefundPoint()), c.getReason(), c.getStatus(), c.getCreatedAt(),
                                c.getCompletedAt()))
                        .toList(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }
}
