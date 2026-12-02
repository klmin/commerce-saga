package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 응답(payment -> order): 부분 환불을 접수했다 (ADR 0024). PG 환불은 결제 서비스가 끝까지 한다.
 * 오케스트레이터는 지금 처리 중인 취소 건과 cancellationId 가 다르면 무시한다(늦게 온 앞 취소의 응답).
 */
public record PaymentPartiallyRefunded(UUID orderId, UUID cancellationId) {

    public static final String TYPE = "PaymentPartiallyRefunded";
}
