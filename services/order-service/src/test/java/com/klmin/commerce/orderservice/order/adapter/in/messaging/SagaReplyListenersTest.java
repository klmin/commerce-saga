package com.klmin.commerce.orderservice.order.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.CouponRestored;
import com.klmin.commerce.contract.coupon.CouponUseFailed;
import com.klmin.commerce.contract.coupon.CouponUsed;
import com.klmin.commerce.contract.inventory.StockLinesReturned;
import com.klmin.commerce.contract.inventory.StockReleased;
import com.klmin.commerce.contract.payment.PaymentPartiallyRefunded;
import com.klmin.commerce.contract.point.PointPartiallyRefunded;
import com.klmin.commerce.contract.inventory.StockReservationFailed;
import com.klmin.commerce.contract.inventory.StockReserved;
import com.klmin.commerce.contract.payment.PaymentApproved;
import com.klmin.commerce.contract.payment.PaymentCancelled;
import com.klmin.commerce.contract.payment.PaymentFailed;
import com.klmin.commerce.contract.point.PointRefunded;
import com.klmin.commerce.contract.point.PointUseFailed;
import com.klmin.commerce.contract.point.PointUsed;
import com.klmin.commerce.orderservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.orderservice.order.application.port.in.HandleSagaReplyUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class SagaReplyListenersTest {

    static final UUID MESSAGE_ID = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private final HandleSagaReplyUseCase useCase = mock(HandleSagaReplyUseCase.class);
    private final JsonMapper json = new JsonMapper();
    private final InventoryReplyListener inventory = new InventoryReplyListener(useCase, json);
    private final PointReplyListener point = new PointReplyListener(useCase, json);
    private final PaymentReplyListener payment = new PaymentReplyListener(useCase, json);
    private final CouponReplyListener coupon = new CouponReplyListener(useCase, json);
    private final UUID orderId = UUID.randomUUID();

    private static ConsumerRecord<String, String> record(String topic, String type, String value) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(topic, 0, 0L, "k", value);
        record.headers().add(MessageHeaders.ID, MESSAGE_ID.toString().getBytes(StandardCharsets.UTF_8));
        if (type != null) {
            record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    private String ok() {
        return "{\"orderId\":\"" + orderId + "\"}";
    }

    private String failed(String reason) {
        return "{\"orderId\":\"" + orderId + "\",\"reason\":\"" + reason + "\"}";
    }

    @Test
    void inventoryReplies() {
        inventory.onMessage(record(Topics.INVENTORY_REPLY, StockReserved.TYPE, ok()));
        inventory.onMessage(record(Topics.INVENTORY_REPLY, StockReservationFailed.TYPE, failed("out")));
        inventory.onMessage(record(Topics.INVENTORY_REPLY, StockReleased.TYPE, ok()));

        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.STOCK_RESERVED));
        verify(useCase).handle(MESSAGE_ID, new SagaReplyCommand(orderId, SagaEventType.STOCK_RESERVATION_FAILED, "out"));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.STOCK_RELEASED));
    }

    @Test
    void pointReplies() {
        point.onMessage(record(Topics.POINT_REPLY, PointUsed.TYPE, ok()));
        point.onMessage(record(Topics.POINT_REPLY, PointUseFailed.TYPE, failed("insufficient")));
        point.onMessage(record(Topics.POINT_REPLY, PointRefunded.TYPE, ok()));

        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.POINT_USED));
        verify(useCase).handle(MESSAGE_ID, new SagaReplyCommand(orderId, SagaEventType.POINT_USE_FAILED, "insufficient"));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.POINT_REFUNDED));
    }

    @Test
    void paymentReplies() {
        payment.onMessage(record(Topics.PAYMENT_REPLY, PaymentApproved.TYPE,
                "{\"orderId\":\"" + orderId + "\",\"paymentId\":\"" + UUID.randomUUID() + "\"}"));
        payment.onMessage(record(Topics.PAYMENT_REPLY, PaymentFailed.TYPE, failed("declined")));
        payment.onMessage(record(Topics.PAYMENT_REPLY, PaymentCancelled.TYPE, ok()));

        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.PAYMENT_APPROVED));
        verify(useCase).handle(MESSAGE_ID, new SagaReplyCommand(orderId, SagaEventType.PAYMENT_FAILED, "declined"));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.PAYMENT_CANCELLED));
    }

    // 쿠폰 응답 (ADR 0028). CouponRestored 는 보상·완료 후 전체 취소 모두 같은 응답이라 취소 건 id 가 없다
    @Test
    void couponReplies() {
        coupon.onMessage(record(Topics.COUPON_REPLY, CouponUsed.TYPE, ok()));
        coupon.onMessage(record(Topics.COUPON_REPLY, CouponUseFailed.TYPE, failed("ALREADY_USED")));
        coupon.onMessage(record(Topics.COUPON_REPLY, CouponRestored.TYPE, ok()));

        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.COUPON_USED));
        verify(useCase).handle(MESSAGE_ID,
                new SagaReplyCommand(orderId, SagaEventType.COUPON_USE_FAILED, "ALREADY_USED"));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.of(orderId, SagaEventType.COUPON_RESTORED));
    }

    // 부분 취소 응답 (ADR 0024): 취소 건 id 를 그대로 넘긴다
    @Test
    void partialCancelReplies_carryCancellationId() {
        UUID cancellationId = UUID.randomUUID();
        String body = "{\"orderId\":\"" + orderId + "\",\"cancellationId\":\"" + cancellationId + "\"}";

        payment.onMessage(record(Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, body));
        point.onMessage(record(Topics.POINT_REPLY, PointPartiallyRefunded.TYPE, body));
        inventory.onMessage(record(Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, body));

        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.ofCancellation(orderId,
                SagaEventType.PAYMENT_PARTIALLY_REFUNDED, cancellationId));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.ofCancellation(orderId,
                SagaEventType.POINT_PARTIALLY_REFUNDED, cancellationId));
        verify(useCase).handle(MESSAGE_ID, SagaReplyCommand.ofCancellation(orderId,
                SagaEventType.STOCK_LINES_RETURNED, cancellationId));
    }

    // 취소 건 id 가 없으면 어느 취소 건의 응답인지 알 수 없다: 재시도하지 않고 DLT
    @Test
    void partialCancelReply_withoutCancellationId_isNonRetryable() {
        assertThatThrownBy(() -> payment.onMessage(record(Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, ok())))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> point.onMessage(record(Topics.POINT_REPLY, PointPartiallyRefunded.TYPE, ok())))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> inventory.onMessage(record(Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, ok())))
                .isInstanceOf(NonRetryableMessageException.class);
        assertNonRetryable(inventory::onMessage, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE);
        verifyNoInteractions(useCase);
    }

    @Test
    void invalidMessages_areNonRetryable_onEveryReplyTopic() {
        assertNonRetryable(inventory::onMessage, Topics.INVENTORY_REPLY, StockReserved.TYPE);
        assertNonRetryable(point::onMessage, Topics.POINT_REPLY, PointUsed.TYPE);
        assertNonRetryable(payment::onMessage, Topics.PAYMENT_REPLY, PaymentFailed.TYPE);
        assertNonRetryable(coupon::onMessage, Topics.COUPON_REPLY, CouponUseFailed.TYPE);
        verifyNoInteractions(useCase);
    }

    @Test
    void missingOrInvalidIdHeader_isNonRetryable() {
        ConsumerRecord<String, String> missing = new ConsumerRecord<>(Topics.POINT_REPLY, 0, 0L, "k", ok());
        missing.headers().add(MessageHeaders.TYPE, PointUsed.TYPE.getBytes(StandardCharsets.UTF_8));
        ConsumerRecord<String, String> invalid = record(Topics.POINT_REPLY, PointUsed.TYPE, ok());
        invalid.headers().add(MessageHeaders.ID, "not-a-uuid".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> point.onMessage(missing)).isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> point.onMessage(invalid)).isInstanceOf(NonRetryableMessageException.class);
        verifyNoInteractions(useCase);
    }

    private void assertNonRetryable(Consumer<ConsumerRecord<String, String>> listener, String topic, String type) {
        assertThatThrownBy(() -> listener.accept(record(topic, type, "null")))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.accept(record(topic, type, null)))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.accept(record(topic, type, "{\"reason\":\"x\"}")))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.accept(record(topic, "Unknown", ok())))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.accept(record(topic, null, ok())))
                .isInstanceOf(NonRetryableMessageException.class);
        ConsumerRecord<String, String> nullValueHeader = record(topic, null, ok());
        nullValueHeader.headers().add(MessageHeaders.TYPE, null);
        assertThatThrownBy(() -> listener.accept(nullValueHeader))
                .isInstanceOf(NonRetryableMessageException.class);
    }
}
