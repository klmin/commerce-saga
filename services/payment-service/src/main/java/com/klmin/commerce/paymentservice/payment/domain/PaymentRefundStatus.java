package com.klmin.commerce.paymentservice.payment.domain;

/** 부분 환불 상태: 요청을 기록하고 응답함 → PG 환불 끝남 (ADR 0024) */
public enum PaymentRefundStatus {
    REQUESTED,
    REFUNDED
}
