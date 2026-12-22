package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * 결제창이 돌려준 결제 인증 (ADR 0043).
 *
 * @param paymentKey 결제 인증의 키
 * @param amount     인증한 금액 (주문의 결제 금액과 같아야 한다, 다르면 409)
 */
record SubmitPaymentRequest(
        @NotBlank @Size(max = OrderSaga.PAYMENT_KEY_MAX_LENGTH) String paymentKey,
        @NotNull @Positive Long amount) {

    SubmitPaymentCommand toCommand(UUID orderId, UUID userId) {
        return new SubmitPaymentCommand(orderId, userId, paymentKey, amount);
    }
}
