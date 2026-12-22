package com.klmin.commerce.paymentservice.payment.application;

import java.util.UUID;

/**
 * PG 승인 결과를 모른다: 제한 시간 안에 응답이 없거나, PG 가 일시 오류(5xx 등)로 답했다. 승인됐는지 알 수 없으므로
 * 실패로 응답하지 않고 결제를 UNKNOWN 으로 기록한 뒤 PG 조회로 확정한다 (ADR 0007)
 */
public class PaymentGatewayTimeoutException extends RuntimeException {

    public PaymentGatewayTimeoutException(UUID orderId) {
        super("PG response timeout: orderId=" + orderId);
    }

    public PaymentGatewayTimeoutException(UUID orderId, String detail, Throwable cause) {
        super("PG result unknown: orderId=" + orderId + ", " + detail, cause);
    }
}
