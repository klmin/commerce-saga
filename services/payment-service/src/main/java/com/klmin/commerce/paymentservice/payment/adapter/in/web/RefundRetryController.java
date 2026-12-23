package com.klmin.commerce.paymentservice.payment.adapter.in.web;

import com.klmin.commerce.paymentservice.payment.application.port.in.RetryFailedRefundsUseCase;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** PG 가 거절해 멈춘 환불의 재시도 (ADR 0045). {@code /admin/**} 는 ADMIN 역할만 (SecurityConfig) */
@RestController
@RequestMapping("/admin/payments")
class RefundRetryController {

    private final RetryFailedRefundsUseCase retryFailedRefundsUseCase;

    RefundRetryController(RetryFailedRefundsUseCase retryFailedRefundsUseCase) {
        this.retryFailedRefundsUseCase = retryFailedRefundsUseCase;
    }

    @PostMapping("/{orderId}/refunds/retry")
    RetryResponse retry(@PathVariable UUID orderId) {
        return new RetryResponse(retryFailedRefundsUseCase.retryFailedRefunds(orderId));
    }

    /** @param retried 다시 대기로 돌린 환불 수 */
    record RetryResponse(int retried) {
    }
}
