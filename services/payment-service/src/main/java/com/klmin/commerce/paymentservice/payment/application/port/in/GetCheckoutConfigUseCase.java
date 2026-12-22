package com.klmin.commerce.paymentservice.payment.application.port.in;

/** 화면이 결제창을 띄우는 데 필요한 설정 (ADR 0043). 서버가 쓰는 PG 와 화면의 결제창이 늘 같게 */
public interface GetCheckoutConfigUseCase {

    CheckoutConfig checkoutConfig();

    /**
     * @param gateway   {@code fake}(테스트 결제 버튼) | {@code toss}(토스 결제위젯)
     * @param clientKey 토스 클라이언트 키(공개 값). fake 면 null
     */
    record CheckoutConfig(String gateway, String clientKey) {
    }
}
