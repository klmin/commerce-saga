package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.UUID;

/** PG 가 거절해 멈춘 환불을 운영자가 다시 시도한다 (ADR 0045). 거절 원인(키 설정 등)을 고친 뒤 부른다 */
public interface RetryFailedRefundsUseCase {

    /**
     * 주문의 실패한 환불(전체·부분)을 모두 다시 대기로 돌린다. PG 환불은 보정이 한다.
     *
     * @return 다시 대기로 돌린 환불 수. 실패한 환불이 없으면 0 (여러 번 불러도 안전)
     * @throws com.klmin.commerce.paymentservice.payment.application.PaymentNotFoundException 결제가 없음
     */
    int retryFailedRefunds(UUID orderId);
}
