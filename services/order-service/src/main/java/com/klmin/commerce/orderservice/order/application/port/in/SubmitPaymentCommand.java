package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.Objects;
import java.util.UUID;

/**
 * 사용자가 결제창에서 인증한 결제 (ADR 0043). userId 는 토큰의 sub: 본인 주문만.
 *
 * @param paymentKey 결제 인증의 키 (결제창이 돌려준 값)
 * @param amount     결제창에서 인증한 금액. 주문의 결제 금액과 같아야 한다
 */
public record SubmitPaymentCommand(UUID orderId, UUID userId, String paymentKey, long amount) {

    public SubmitPaymentCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(userId, "userId");
    }
}
