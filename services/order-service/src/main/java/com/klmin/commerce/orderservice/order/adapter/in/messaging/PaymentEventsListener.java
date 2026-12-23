package com.klmin.commerce.orderservice.order.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.RefundCompleted;
import com.klmin.commerce.contract.payment.RefundFailed;
import com.klmin.commerce.contract.payment.RefundStarted;
import com.klmin.commerce.orderservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundUseCase;
import com.klmin.commerce.orderservice.order.domain.RefundStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * payment.events 구독: 환불 상태를 읽기 모델에 반영한다 (ADR 0045). Saga 응답(payment.reply)과 달리 주문을 진행시키지 않는다.
 * 이벤트 토픽 규칙대로 관심 없는 타입은 건너뛰고, type 헤더가 없거나 비면 DLT. 오류 처리는 InventoryReplyListener 와 같다
 */
@Component
class PaymentEventsListener {

    private final RecordRefundUseCase recordRefundUseCase;
    private final JsonMapper json;

    PaymentEventsListener(RecordRefundUseCase recordRefundUseCase, JsonMapper json) {
        this.recordRefundUseCase = recordRefundUseCase;
        this.json = json;
    }

    @KafkaListener(topics = Topics.PAYMENT_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        String type = Messages.type(record);
        if (type == null || type.isBlank()) {
            throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
        }
        switch (type) {
            case RefundStarted.TYPE -> {
                RefundStarted e = Messages.read(json, record, RefundStarted.class);
                apply(record, e.orderId(), e.cancellationId(), e.amount(), RefundStatus.PENDING, null);
            }
            case RefundCompleted.TYPE -> {
                RefundCompleted e = Messages.read(json, record, RefundCompleted.class);
                apply(record, e.orderId(), e.cancellationId(), e.amount(), RefundStatus.REFUNDED, null);
            }
            case RefundFailed.TYPE -> {
                RefundFailed e = Messages.read(json, record, RefundFailed.class);
                apply(record, e.orderId(), e.cancellationId(), e.amount(), RefundStatus.FAILED, e.reason());
            }
            default -> { }
        }
    }

    private void apply(ConsumerRecord<String, String> record, UUID orderId, UUID cancellationId, long amount,
                       RefundStatus status, String reason) {
        Messages.requireOrderId(orderId, record);
        if (amount <= 0) {
            throw new NonRetryableMessageException("amount must be positive: " + Messages.describe(record));
        }
        recordRefundUseCase.record(Messages.messageId(record),
                new RecordRefundCommand(orderId, cancellationId, amount, status, reason));
    }
}
