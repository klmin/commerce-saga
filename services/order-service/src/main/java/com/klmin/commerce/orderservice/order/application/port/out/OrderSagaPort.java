package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.application.port.in.StuckSagaResult;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderSagaPort {

    Optional<OrderSaga> findByOrderId(UUID orderId);

    /**
     * Saga 행을 비관적 락(SELECT ... FOR UPDATE)으로 잠가 가져온다. 응답은 세 토픽(inventory/point/payment.reply)의
     * 서로 다른 리스너로 오므로, 같은 주문의 응답 처리를 이 락으로 줄 세운다.
     */
    Optional<OrderSaga> findByOrderIdForUpdate(UUID orderId);

    /**
     * 끝나지 않았고 오래 바뀌지 않은 Saga 의 주문 id 와 trace 문맥 (오래 멈춘 순, 최대 {@code limit} 개).
     * 결제 인증 대기는 {@code awaitingPaymentBefore}, 그 밖은 {@code updatedBefore} 까지(포함) 마지막으로 바뀐 것.
     * 사용자가 결제창에 머무는 Saga 가 스캔마다 걸려 정말 멈춘 Saga 를 밀어내지 않게 나눈다 (ADR 0043).
     * 잠그지 않는다. 처리할 때 {@link #findByOrderIdForUpdate} 로 잠근 뒤 다시 판단한다
     */
    List<StuckSagaResult> findStuckSagas(Instant updatedBefore, Instant awaitingPaymentBefore, int limit);

    /** 지금 trace 문맥도 함께 저장한다 (ADR 0022) */
    void insert(OrderSaga saga);

    /** 지금 trace 문맥이 있으면 그것으로 바꾼다. 없으면 저장된 문맥을 그대로 둔다 (ADR 0022) */
    void update(OrderSaga saga);
}
