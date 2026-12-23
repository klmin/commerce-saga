package com.klmin.commerce.paymentservice.payment.application;

import java.util.UUID;

/** PG 가 환불을 영구 거절했다: 같은 요청을 다시 보내도 결과가 같다. 재시도를 멈추고 운영자에게 넘긴다 (ADR 0045) */
public class RefundRejectedException extends RuntimeException {

    private final String reason;

    public RefundRejectedException(UUID orderId, String reason) {
        super("PG rejected refund: orderId=" + orderId + ", " + reason);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
