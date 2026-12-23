package com.klmin.commerce.orderservice.order.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.RefundCompleted;
import com.klmin.commerce.contract.payment.RefundFailed;
import com.klmin.commerce.contract.payment.RefundStarted;
import com.klmin.commerce.orderservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundUseCase;
import com.klmin.commerce.orderservice.order.domain.RefundStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** payment.events → 환불 읽기 모델 (ADR 0045) */
class PaymentEventsListenerTest {

    private static final UUID MESSAGE_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CANCELLATION_ID = UUID.randomUUID();

    private final RecordRefundUseCase useCase = mock(RecordRefundUseCase.class);
    private final JsonMapper json = new JsonMapper();
    private final PaymentEventsListener listener = new PaymentEventsListener(useCase, json);

    @Test
    void refundEvents_becomeRefundStatus() {
        listener.onMessage(record(RefundStarted.TYPE, new RefundStarted(ORDER_ID, CANCELLATION_ID, 1_000L)));
        listener.onMessage(record(RefundFailed.TYPE, new RefundFailed(ORDER_ID, CANCELLATION_ID, 1_000L, "거절")));
        listener.onMessage(record(RefundCompleted.TYPE, new RefundCompleted(ORDER_ID, null, 5_000L)));

        verify(useCase).record(MESSAGE_ID,
                new RecordRefundCommand(ORDER_ID, CANCELLATION_ID, 1_000L, RefundStatus.PENDING, null));
        verify(useCase).record(MESSAGE_ID,
                new RecordRefundCommand(ORDER_ID, CANCELLATION_ID, 1_000L, RefundStatus.FAILED, "거절"));
        verify(useCase).record(MESSAGE_ID,
                new RecordRefundCommand(ORDER_ID, null, 5_000L, RefundStatus.REFUNDED, null));
    }

    @Test
    void unknownType_isSkipped() {
        listener.onMessage(record("PaymentSettled", "{}"));

        verifyNoInteractions(useCase);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void missingType_goesToDlt(String type) {
        assertNonRetryable(record(type, new RefundStarted(ORDER_ID, null, 1_000L)));
    }

    // 다시 받아도 같은 내용이라 재시도하지 않는다. 재시도하면 이 파티션이 막힌다
    @Test
    void invalidPayload_goesToDlt() {
        assertNonRetryable(record(RefundStarted.TYPE, (String) null));
        assertNonRetryable(record(RefundStarted.TYPE, new RefundStarted(null, null, 1_000L)));
        assertNonRetryable(record(RefundStarted.TYPE, new RefundStarted(ORDER_ID, null, 0L)));
        ConsumerRecord<String, String> withoutId = record(RefundStarted.TYPE, new RefundStarted(ORDER_ID, null, 1L));
        withoutId.headers().remove(MessageHeaders.ID);
        assertNonRetryable(withoutId);
    }

    private void assertNonRetryable(ConsumerRecord<String, String> record) {
        assertThatThrownBy(() -> listener.onMessage(record)).isInstanceOf(NonRetryableMessageException.class);
        verifyNoInteractions(useCase);
    }

    private ConsumerRecord<String, String> record(String type, Object payload) {
        return record(type, json.writeValueAsString(payload));
    }

    private static ConsumerRecord<String, String> record(String type, String value) {
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>(Topics.PAYMENT_EVENTS, 0, 0L, ORDER_ID.toString(), value);
        record.headers().add(MessageHeaders.ID, MESSAGE_ID.toString().getBytes(StandardCharsets.UTF_8));
        if (type != null) {
            record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }
}
