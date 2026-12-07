package com.klmin.commerce.orderservice.order.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.CouponRestored;
import com.klmin.commerce.contract.coupon.CouponUseFailed;
import com.klmin.commerce.contract.coupon.CouponUsed;
import com.klmin.commerce.orderservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.orderservice.order.application.port.in.HandleSagaReplyUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** coupon.reply 소비 (ADR 0028). 오류 처리는 InventoryReplyListener 와 같다 */
@Component
class CouponReplyListener {

    private final HandleSagaReplyUseCase handleSagaReplyUseCase;
    private final JsonMapper json;

    CouponReplyListener(HandleSagaReplyUseCase handleSagaReplyUseCase, JsonMapper json) {
        this.handleSagaReplyUseCase = handleSagaReplyUseCase;
        this.json = json;
    }

    @KafkaListener(topics = Topics.COUPON_REPLY)
    void onMessage(ConsumerRecord<String, String> record) {
        String type = Messages.type(record);
        SagaReplyCommand reply = switch (type) {
            case CouponUsed.TYPE -> SagaReplyCommand.of(Messages.requireOrderId(
                    Messages.read(json, record, CouponUsed.class).orderId(), record), SagaEventType.COUPON_USED);
            case CouponUseFailed.TYPE -> {
                CouponUseFailed m = Messages.read(json, record, CouponUseFailed.class);
                yield new SagaReplyCommand(Messages.requireOrderId(m.orderId(), record),
                        SagaEventType.COUPON_USE_FAILED, m.reason());
            }
            case CouponRestored.TYPE -> SagaReplyCommand.of(Messages.requireOrderId(
                    Messages.read(json, record, CouponRestored.class).orderId(), record),
                    SagaEventType.COUPON_RESTORED);
            case null -> throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
            default -> throw new NonRetryableMessageException(
                    "unknown type " + type + ": " + Messages.describe(record));
        };
        handleSagaReplyUseCase.handle(Messages.messageId(record), reply);
    }
}
