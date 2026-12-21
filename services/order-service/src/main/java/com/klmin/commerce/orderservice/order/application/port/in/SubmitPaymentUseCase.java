package com.klmin.commerce.orderservice.order.application.port.in;

public interface SubmitPaymentUseCase {

    /**
     * 결제 인증을 받아 결제 승인을 요청한다 (ADR 0043). 결제 인증 대기 중일 때만, 금액이 주문의 결제 금액과 같을 때만.
     * 같은 키로 다시 보내면 아무것도 바꾸지 않는다. 남의 주문이거나 없는 주문이면 {@code OrderNotFoundException}(404),
     * 받을 수 없으면 {@code PaymentConflictException}(409)
     *
     * @return 이번 요청으로 접수했으면 true (응답 202), 같은 결제 인증을 이미 받았으면 false (응답 200)
     */
    boolean submitPayment(SubmitPaymentCommand command);
}
