package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.Objects;
import java.util.UUID;

/**
 * 결제 승인 요청. paymentKey 는 사용자가 결제창에서 받은 결제 인증 키(ADR 0043). 토스 PG 는 이 키로 승인하고,
 * 가짜 PG 는 쓰지 않는다. 토스로 바꾸기 전 order-service 가 보낸 Pay 에는 없다(null)
 */
public record PayCommand(UUID orderId, UUID userId, long amount, String paymentKey) {

    public PayCommand {
        Objects.requireNonNull(orderId, "orderId");
    }

    public PayCommand(UUID orderId, UUID userId, long amount) {
        this(orderId, userId, amount, null);
    }
}
