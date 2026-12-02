package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;

/** 주문 결과 이벤트(order.events) 발행. 구현은 outbox 저장이라 호출한 트랜잭션과 함께 커밋된다 */
public interface OrderEventPort {

    void orderCompleted(Order order);

    /** @param afterCompletion 완료됐던 주문을 사용자가 취소했다 (ADR 0020) */
    void orderCancelled(Order order, boolean afterCompletion);

    /** 완료된 주문의 일부 줄 취소가 끝남 (ADR 0024). 마지막 줄까지 취소됐으면 이것 대신 orderCancelled 만 */
    void orderPartiallyCancelled(Order order, OrderCancellation cancellation);
}
