package com.klmin.commerce.paymentservice.payment.application.service;

import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 결제창 설정 (ADR 0043). 결제 승인에 쓰는 PG({@code payment.gateway})를 그대로 알려 준다. 화면 빌드에 넣으면 이미지·정적 파일이
 * 환경마다 달라지고 서버 설정과 어긋날 수 있어서 서버가 내려 준다. 토스면 클라이언트 키(공개 값)가 꼭 있어야 기동한다
 */
@Service
class CheckoutConfigService implements GetCheckoutConfigUseCase {

    static final String TOSS = "toss";
    static final String FAKE = "fake";

    private final CheckoutConfig config;

    CheckoutConfigService(@Value("${payment.gateway:fake}") String gateway,
                          @Value("${payment.toss.client-key:}") String clientKey) {
        if (!TOSS.equals(gateway)) {
            this.config = new CheckoutConfig(FAKE, null);
            return;
        }
        if (clientKey.isBlank()) {
            throw new IllegalStateException("payment.toss.client-key (TOSS_CLIENT_KEY) is required for payment.gateway=toss");
        }
        this.config = new CheckoutConfig(TOSS, clientKey);
    }

    @Override
    public CheckoutConfig checkoutConfig() {
        return config;
    }
}
