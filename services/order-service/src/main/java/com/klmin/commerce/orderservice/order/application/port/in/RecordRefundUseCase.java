package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.UUID;

public interface RecordRefundUseCase {

    /** 환불 상태를 읽기 모델에 반영한다. 같은 messageId 는 한 번만 처리하고, 이미 끝난 환불은 바꾸지 않는다 */
    void record(UUID messageId, RecordRefundCommand command);
}
