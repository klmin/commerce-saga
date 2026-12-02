package com.klmin.commerce.pointservice.point.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.point.RefundPoint;
import com.klmin.commerce.contract.point.RefundPointPartially;
import com.klmin.commerce.contract.point.UsePoint;
import com.klmin.commerce.pointservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.pointservice.point.application.PartialPointRefundRejectedException;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointPartiallyCommand;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointPartiallyUseCase;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointUseCase;
import com.klmin.commerce.pointservice.point.application.port.in.UsePointCommand;
import com.klmin.commerce.pointservice.point.application.port.in.UsePointUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * point.command 소비 (UsePoint, RefundPoint, RefundPointPartially). 부분 환불은 취소 건마다 한 번만 돌려준다 (ADR 0024). 처리 중 일시 오류는 복구될 때까지 재시도하고,
 * 재시도해도 같은 오류(본문·헤더 이상)는 DLT 에 보존된다 (KafkaErrorHandlingConfig).
 * 같은 메시지의 재전달은 processed_message(id 헤더)로, 내용이 같은 다른 메시지는 주문별 사용 기록(point_usages)으로
 * 걸러져 두 번 차감·환불되지 않는다 (ADR 0006).
 */
@Component
class PointCommandListener {

    private final UsePointUseCase usePointUseCase;
    private final RefundPointUseCase refundPointUseCase;
    private final RefundPointPartiallyUseCase refundPartiallyUseCase;
    private final JsonMapper json;

    PointCommandListener(UsePointUseCase usePointUseCase, RefundPointUseCase refundPointUseCase,
                         RefundPointPartiallyUseCase refundPartiallyUseCase, JsonMapper json) {
        this.usePointUseCase = usePointUseCase;
        this.refundPointUseCase = refundPointUseCase;
        this.refundPartiallyUseCase = refundPartiallyUseCase;
        this.json = json;
    }

    @KafkaListener(topics = Topics.POINT_COMMAND)
    void onMessage(ConsumerRecord<String, String> record) {
        // 커맨드 토픽에는 계약에 정한 타입만 온다. 헤더가 없거나 모르는 타입이면 DLT 로 보존한다
        String type = Messages.type(record);
        switch (type) {
            case UsePoint.TYPE -> {
                UsePoint command = Messages.read(json, record, UsePoint.class);
                usePointUseCase.use(Messages.messageId(record),
                        new UsePointCommand(Messages.requireOrderId(command.orderId(), record),
                                command.userId(), command.amount()));
            }
            case RefundPoint.TYPE -> {
                RefundPoint command = Messages.read(json, record, RefundPoint.class);
                refundPointUseCase.refund(Messages.messageId(record),
                        Messages.requireOrderId(command.orderId(), record));
            }
            case RefundPointPartially.TYPE -> {
                RefundPointPartially command = Messages.read(json, record, RefundPointPartially.class);
                // 취소 건 id 와 양수 포인트는 order 가 항상 채운다(포인트 환불 0 이면 커맨드 자체를 보내지 않음, ADR 0024)
                if (command.cancellationId() == null) {
                    throw new NonRetryableMessageException(
                            "RefundPointPartially cancellationId missing: " + Messages.describe(record));
                }
                if (command.amount() <= 0) {
                    throw new NonRetryableMessageException(
                            "invalid RefundPointPartially amount: " + Messages.describe(record));
                }
                UUID messageId = Messages.messageId(record);
                try {
                    refundPartiallyUseCase.refundPartially(messageId, new RefundPointPartiallyCommand(
                            Messages.requireOrderId(command.orderId(), record), command.cancellationId(),
                            command.amount()));
                } catch (PartialPointRefundRejectedException e) {
                    // 사용 기록과 맞지 않는 데이터 불일치. 다시 처리해도 같으므로 DLT 에 보존한다
                    throw new NonRetryableMessageException(e.getMessage() + ": " + Messages.describe(record));
                }
            }
            case null -> throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
            default -> throw new NonRetryableMessageException(
                    "unknown type " + type + ": " + Messages.describe(record));
        }
    }
}
