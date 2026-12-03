package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface StockReservationJpaRepository extends JpaRepository<StockReservationJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReservationJpaEntity r where r.orderId = :orderId")
    Optional<StockReservationJpaEntity> findByIdForUpdate(@Param("orderId") UUID orderId);

    // 주문들의 예약 줄 상품 (커맨드 묶음이 먼저 잠글 재고 행, ADR 0027)
    @Query(value = "select distinct product_id from stock_reservation_lines where order_id in (:orderIds) and product_id is not null",
            nativeQuery = true)
    List<UUID> findProductIdsByOrderIds(@Param("orderIds") Collection<UUID> orderIds);
}
