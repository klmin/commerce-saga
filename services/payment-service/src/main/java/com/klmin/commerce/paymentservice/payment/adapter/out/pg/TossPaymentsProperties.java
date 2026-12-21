package com.klmin.commerce.paymentservice.payment.adapter.out.pg;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

/**
 * 토스페이먼츠 API (ADR 0043). {@code payment.gateway=toss} 일 때만 읽는다.
 *
 * @param baseUrl        API 주소
 * @param secretKey      시크릿 키(테스트는 {@code test_sk_}·{@code test_gsk_}). 저장소에 두지 않고 환경 변수로 받는다
 * @param connectTimeout 연결 제한 시간
 * @param readTimeout    응답 제한 시간. 넘으면 승인은 "결과 모름"(UNKNOWN) → 조회로 확정
 */
@ConfigurationProperties("payment.toss")
record TossPaymentsProperties(@DefaultValue("https://api.tosspayments.com") URI baseUrl,
                              String secretKey,
                              @DefaultValue("3s") Duration connectTimeout,
                              @DefaultValue("10s") Duration readTimeout) {

    /** 토스를 쓸 때만 부른다(설정 스캔으로 늘 묶이므로 생성자에서 검사하지 않는다) */
    void requireSecretKey() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("payment.toss.secret-key (TOSS_SECRET_KEY) is required for payment.gateway=toss");
        }
    }

    // 시크릿 키가 로그·예외 메시지에 남지 않게 한다
    @Override
    public String toString() {
        return "TossPaymentsProperties[baseUrl=" + baseUrl + ", secretKey=***, connectTimeout=" + connectTimeout
                + ", readTimeout=" + readTimeout + "]";
    }
}
