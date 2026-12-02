package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface OrderCancellationJpaRepository extends JpaRepository<OrderCancellationJpaEntity, UUID> {

    /** 요청 순 */
    List<OrderCancellationJpaEntity> findByOrderIdOrderByCreatedAtAscIdAsc(UUID orderId);
}
