package com.klmin.commerce.paymentservice.payment.application.port.out;

import com.klmin.commerce.paymentservice.payment.domain.Money;

import java.util.UUID;

/**
 * 환불의 시작·완료·실패를 알린다 ({@code payment.events}, ADR 0045). 구현은 outbox 저장이라 호출한 트랜잭션과 함께 커밋된다.
 * cancellationId 는 부분 환불의 취소 건 id, 결제 전체 환불이면 null
 */
public interface PublishRefundEventPort {

    void refundStarted(UUID orderId, UUID cancellationId, Money amount);

    void refundCompleted(UUID orderId, UUID cancellationId, Money amount);

    void refundFailed(UUID orderId, UUID cancellationId, Money amount, String reason);
}
