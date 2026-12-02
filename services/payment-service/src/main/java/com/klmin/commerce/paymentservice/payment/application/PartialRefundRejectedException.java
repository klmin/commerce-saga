package com.klmin.commerce.paymentservice.payment.application;

/**
 * 부분 환불 요청이 결제 기록과 맞지 않는다 (결제 없음·승인 아님·한도 초과, 같은 취소 건인데 주문·금액이 다름).
 * order 가 정한 금액과 결제 기록이 어긋난 데이터 불일치라 다시 처리해도 같다 → 리스너가 DLT 로 보낸다 (ADR 0024)
 */
public class PartialRefundRejectedException extends RuntimeException {

    public PartialRefundRejectedException(String message) {
        super(message);
    }
}
