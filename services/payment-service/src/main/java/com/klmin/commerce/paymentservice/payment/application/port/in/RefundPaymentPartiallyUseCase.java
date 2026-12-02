package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.UUID;

/**
 * 완료된 주문의 부분 취소에 따른 부분 환불 (ADR 0024). 요청을 기록하고 바로 응답한다. PG 부분 환불은 보정이 끝까지 한다.
 *
 * @throws com.klmin.commerce.paymentservice.payment.application.PartialRefundRejectedException 결제 기록과 맞지 않음
 */
public interface RefundPaymentPartiallyUseCase {

    void refundPartially(UUID messageId, RefundPaymentPartiallyCommand command);
}
