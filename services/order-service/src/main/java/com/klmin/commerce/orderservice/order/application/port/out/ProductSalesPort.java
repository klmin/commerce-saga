package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.domain.ProductSales;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 상품의 판매 수량과 마지막으로 알린 값 (ADR 0064) */
public interface ProductSalesPort {

    /** {@code since} 뒤에 완료된 주문의 수량이 알린 것과 다른 상품 */
    List<UUID> findOutdated(Instant since, int limit);

    /** 마지막으로 알린 값. 트랜잭션이 끝날 때까지 이 상품을 잠근다 */
    ProductSales lock(UUID productId);

    /** {@code since} 뒤에 완료된 주문의 수량. 취소·반품이 끝난 줄은 뺀다 */
    long count(UUID productId, Instant since);

    void save(ProductSales sales);
}
