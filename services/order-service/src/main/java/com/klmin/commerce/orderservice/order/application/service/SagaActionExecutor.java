package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.common.error.InvariantViolationException;
import com.klmin.commerce.orderservice.order.application.port.out.LoadOrderPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderEventPort;
import com.klmin.commerce.orderservice.order.application.port.out.SagaCommandPort;
import com.klmin.commerce.orderservice.order.application.port.out.SagaOutcomePort;
import com.klmin.commerce.orderservice.order.application.port.out.SaveOrderPort;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.ProductId;
import com.klmin.commerce.orderservice.order.domain.SagaAction;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Saga 전이 결과({@link SagaAction})를 실행한다: 다음 커맨드 outbox 저장, 끝났으면 주문 상태 반영 + 결과 이벤트 + 결과 메트릭.
 * 응답 처리와 타임아웃 처리가 같이 쓴다. 호출한 쪽의 트랜잭션 안에서 Saga 변경과 함께 커밋된다.
 */
final class SagaActionExecutor {

    private final LoadOrderPort loadOrderPort;
    private final SaveOrderPort saveOrderPort;
    private final SagaCommandPort commandPort;
    private final OrderEventPort eventPort;
    private final SagaOutcomePort outcomePort;

    SagaActionExecutor(LoadOrderPort loadOrderPort, SaveOrderPort saveOrderPort, SagaCommandPort commandPort,
                       OrderEventPort eventPort, SagaOutcomePort outcomePort) {
        this.loadOrderPort = loadOrderPort;
        this.saveOrderPort = saveOrderPort;
        this.commandPort = commandPort;
        this.eventPort = eventPort;
        this.outcomePort = outcomePort;
    }

    void execute(SagaAction action, OrderSaga saga, Instant now) {
        UUID orderId = saga.orderId();
        switch (action) {
            case SagaAction.ReserveStock _ -> commandPort.reserveStock(loadOrder(orderId));
            case SagaAction.UsePoint usePoint -> commandPort.usePoint(orderId, saga.userId(), usePoint.amount());
            case SagaAction.Pay pay -> commandPort.pay(orderId, saga.userId(), pay.amount(), pay.paymentKey());
            // 사용자의 결제 인증을 기다린다. 보낼 커맨드가 없다 (ADR 0043)
            case SagaAction.AwaitPayment _ -> {
            }
            case SagaAction.RefundPoint _ -> commandPort.refundPoint(orderId);
            case SagaAction.UseCoupon _ -> commandPort.useCoupon(loadOrder(orderId));
            case SagaAction.RestoreCoupon _ -> commandPort.restoreCoupon(orderId);
            case SagaAction.ReleaseStock _ -> commandPort.releaseStock(orderId);
            case SagaAction.ReturnStock _ -> commandPort.returnStock(orderId);
            case SagaAction.CancelPayment cancel -> commandPort.cancelPayment(orderId, saga.userId(), cancel.amount());
            case SagaAction.RefundPaymentPartially refund ->
                    commandPort.refundPaymentPartially(orderId, refund.cancellationId(), refund.amount());
            case SagaAction.RefundPointPartially refund ->
                    commandPort.refundPointPartially(orderId, refund.cancellationId(), refund.amount());
            case SagaAction.ReturnStockLines returning -> {
                List<ProductId> productIds = loadOrder(orderId).productIdsOf(returning.cancellationId());
                if (productIds.isEmpty()) {
                    throw new InvariantViolationException("cancellation has no lines: orderId=" + orderId
                            + ", cancellationId=" + returning.cancellationId());
                }
                commandPort.returnStockLines(orderId, returning.cancellationId(), productIds);
            }
            // 부분 취소는 Saga 처리 시간 지표에 넣지 않는다 (완료 때 이미 한 번 셌다)
            case SagaAction.FinishPartialCancel finish -> {
                Order order = loadOrder(orderId);
                if (order.completeCancellation(finish.cancellationId(), now)) {
                    saveOrderPort.update(order);
                    // 마지막 줄까지 취소됐으면 주문 취소와 같다: OrderCancelled 만 낸다 (같은 일을 두 이벤트로 알리지 않는다)
                    if (order.status() == OrderStatus.CANCELLED) {
                        eventPort.orderCancelled(order, true);
                    } else {
                        eventPort.orderPartiallyCancelled(order, order.cancellation(finish.cancellationId())
                                .orElseThrow());
                    }
                }
            }
            case SagaAction.Complete _ -> {
                Order order = loadOrder(orderId);
                if (order.complete(now)) {
                    saveOrderPort.update(order);
                    eventPort.orderCompleted(order);
                }
                recordFinished(saga, now);
            }
            case SagaAction.Cancel cancel -> {
                Order order = loadOrder(orderId);
                boolean changed = cancel.afterCompletion()
                        ? order.cancelAfterCompletion(cancel.reason(), now)
                        : order.cancel(cancel.reason(), now);
                if (changed) {
                    saveOrderPort.update(order);
                    eventPort.orderCancelled(order, cancel.afterCompletion());
                }
                // 완료 후 취소는 이미 COMPLETED 로 한 번 셌다. 주문 생성부터 재면 사용자가 기다린 시간이
                // Saga 처리 시간 지표(p50·p95)에 섞이므로 다시 기록하지 않는다
                if (!cancel.afterCompletion()) {
                    recordFinished(saga, now);
                }
            }
            case SagaAction.Ignore _ -> {
                // 호출한 쪽에서 이미 걸렀다
            }
        }
    }

    // Complete·Cancel(완료 후 취소 제외) 은 Saga 가 끝 상태로 바뀌는 전이에서 한 번만 나온다 (끝난 Saga 에 온 응답·타임아웃은 Ignore)
    private void recordFinished(OrderSaga saga, Instant now) {
        outcomePort.sagaFinished(saga.state(), Duration.between(saga.createdAt(), now));
    }

    private Order loadOrder(UUID orderId) {
        return loadOrderPort.findById(orderId)
                .orElseThrow(() -> new InvariantViolationException("saga exists but order is missing: " + orderId));
    }
}
