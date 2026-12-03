package com.klmin.commerce.orderservice.order.adapter.out.product;

import com.klmin.commerce.orderservice.common.resilience.HttpClientCircuitBreakers;
import com.klmin.commerce.orderservice.order.adapter.out.product.ProductApi.ProductsResponse;
import com.klmin.commerce.orderservice.order.application.ProductCatalogUnavailableException;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * product-service 의 공개 조회 {@code GET /products?ids=} 를 동기로 부른다 (ADR 0016).
 * 상태를 바꾸지 않는 조회라 실패·타임아웃은 "결과 모름"이 아니라 그냥 실패(503)다.
 * <p>
 * 연결이 거절된 경우(요청이 서버에 닿지 않음)만 {@code connect-retries} 번까지 간격을 두고 다시 시도한다. 롤링 배포 중에는
 * 서비스 이름이 옛 컨테이너와 아직 포트를 열지 않은 새 컨테이너 둘로 풀리는데, JDK HttpClient 는 주소 하나만 시도하기 때문이다.
 * 간격 뒤 다시 풀면 다른 주소가 잡힌다(JVM DNS 캐시보다 긴 간격). 타임아웃·HTTP 오류(4xx·5xx)는 다시 시도하지 않는다.
 * <p>
 * 다시 시도까지 포함한 조회 한 번을 서킷 브레이커가 한 건으로 센다. 회로가 열려 있으면 product 를 부르지 않고 바로 503 이다.
 * 가격 없이는 주문을 만들 수 없고 뒤에서 대신 지켜 줄 단계도 없어서, 열렸을 때도 실패로 처리한다(fail-closed).
 */
@Component
@EnableConfigurationProperties(ProductCatalogProperties.class)
class ProductCatalogHttpAdapter implements ProductCatalogPort {

    private static final Logger log = LoggerFactory.getLogger(ProductCatalogHttpAdapter.class);

    private final ProductApi api;
    private final int connectRetries;
    private final Duration connectRetryInterval;
    private final boolean circuitBreakerEnabled;
    private final CircuitBreaker circuitBreaker;

    ProductCatalogHttpAdapter(ProductApi api, ProductCatalogProperties properties, MeterRegistry meterRegistry) {
        this.api = api;
        this.connectRetries = properties.connectRetries();
        this.connectRetryInterval = properties.connectRetryInterval();
        this.circuitBreakerEnabled = properties.circuitBreaker().enabled();
        this.circuitBreaker = HttpClientCircuitBreakers.create(ProductApiConfig.GROUP, properties.circuitBreaker(),
                meterRegistry);
    }

    @Override
    public List<CatalogProduct> findByIds(Collection<UUID> productIds) {
        String ids = productIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        return guarded(ids).items().stream()
                .map(p -> new CatalogProduct(p.id(), p.name(), p.price(), p.onSale()))
                .toList();
    }

    private ProductsResponse guarded(String ids) {
        if (!circuitBreakerEnabled) {
            return fetch(ids);
        }
        try {
            return circuitBreaker.executeSupplier(() -> fetch(ids));
        } catch (CallNotPermittedException e) {
            throw new ProductCatalogUnavailableException(e);
        }
    }

    private ProductsResponse fetch(String ids) {
        for (int attempt = 0; ; attempt++) {
            try {
                ProductsResponse response = api.findByIds(ids);
                if (response == null || response.items() == null) {
                    throw new ProductCatalogUnavailableException(new IllegalStateException("empty product response"));
                }
                return response;
            } catch (RestClientException e) {
                if (attempt >= connectRetries || !isConnectionRefused(e)) {
                    throw new ProductCatalogUnavailableException(e);
                }
                log.warn("product-service 연결 거절, {}ms 뒤 다시 시도 ({}/{})", connectRetryInterval.toMillis(),
                        attempt + 1, connectRetries);
                pause(e);
            }
        }
    }

    /**
     * 연결이 거절됐는가 (요청이 서버에 닿지 않아 다시 보내도 안전). 원인 사슬을 바깥부터 본다. JDK HttpClient 의 연결
     * 타임아웃({@code HttpConnectTimeoutException})은 원인으로 ConnectException 을 달고 오므로 타임아웃을 먼저 만나면 아니다
     */
    static boolean isConnectionRefused(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return false;
            }
            if (cause instanceof ConnectException) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }

    private void pause(RestClientException error) {
        try {
            Thread.sleep(connectRetryInterval);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ProductCatalogUnavailableException(error);
        }
    }

    CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }
}
