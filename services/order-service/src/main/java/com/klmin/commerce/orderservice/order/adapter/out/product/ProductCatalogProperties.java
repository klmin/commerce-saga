package com.klmin.commerce.orderservice.order.adapter.out.product;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * product-service 조회 (ADR 0016).
 *
 * @param baseUrl              Gateway 를 거치지 않는 클러스터 안 주소
 * @param timeout              연결·응답 각각의 한도. 넘으면 다시 시도하지 않고 주문을 만들지 않으며 503 (fail-fast)
 * @param connectRetries       연결이 거절됐을 때(요청이 서버에 닿지 않음)만 다시 시도하는 횟수. 0 이면 다시 시도하지 않는다.
 *                             롤링 배포 중 포트를 열기 전의 새 컨테이너 주소가 잡힌 경우를 넘기려는 것이다
 * @param connectRetryInterval 다시 시도하기 전 간격. 다음 시도에서 이름을 다시 풀어 다른 주소가 잡히도록 JVM DNS 캐시
 *                             (EC2 는 {@code networkaddress.cache.ttl} 1초)보다 조금 길게 둔다
 */
@ConfigurationProperties("order.product-catalog")
record ProductCatalogProperties(String baseUrl, Duration timeout,
                                @DefaultValue("2") int connectRetries,
                                @DefaultValue("1100ms") Duration connectRetryInterval) {

    ProductCatalogProperties {
        if (connectRetries < 0) {
            throw new IllegalArgumentException("order.product-catalog.connect-retries must not be negative");
        }
        if (connectRetryInterval == null || connectRetryInterval.isNegative()) {
            throw new IllegalArgumentException("order.product-catalog.connect-retry-interval must not be negative");
        }
    }
}
