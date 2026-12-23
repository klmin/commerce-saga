package com.klmin.commerce.paymentservice.payment.adapter.out.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.RefundCompleted;
import com.klmin.commerce.contract.payment.RefundFailed;
import com.klmin.commerce.contract.payment.RefundStarted;
import com.klmin.commerce.outbox.OutboxWriter;
import com.klmin.commerce.paymentservice.payment.application.port.out.PublishRefundEventPort;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** 환불 이벤트를 outbox 에 저장한다. 메시지 키 = orderId (한 주문의 환불 이벤트는 순서대로) */
@Component
class RefundEventOutboxAdapter implements PublishRefundEventPort {

    private final OutboxWriter outboxWriter;

    RefundEventOutboxAdapter(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void refundStarted(UUID orderId, UUID cancellationId, Money amount) {
        append(orderId, RefundStarted.TYPE, new RefundStarted(orderId, cancellationId, amount.value()));
    }

    @Override
    public void refundCompleted(UUID orderId, UUID cancellationId, Money amount) {
        append(orderId, RefundCompleted.TYPE, new RefundCompleted(orderId, cancellationId, amount.value()));
    }

    @Override
    public void refundFailed(UUID orderId, UUID cancellationId, Money amount, String reason) {
        append(orderId, RefundFailed.TYPE, new RefundFailed(orderId, cancellationId, amount.value(), reason));
    }

    private void append(UUID orderId, String type, Object event) {
        outboxWriter.append(Topics.PAYMENT_EVENTS, orderId.toString(), type, event);
    }
}
