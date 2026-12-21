package com.klmin.commerce.paymentservice.payment.adapter.in.web;

import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase.CheckoutConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 결제창 설정 (ADR 0043): 화면이 테스트 결제 버튼과 토스 결제위젯 중 무엇을 띄울지 */
@RestController
class PaymentCheckoutController {

    private final GetCheckoutConfigUseCase useCase;

    PaymentCheckoutController(GetCheckoutConfigUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/payments/checkout")
    CheckoutConfig checkout() {
        return useCase.checkoutConfig();
    }
}
