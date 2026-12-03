package com.klmin.commerce.orderservice.order.adapter.out.inventory;

import com.klmin.commerce.orderservice.common.resilience.HttpClientCircuitBreakers;
import com.klmin.commerce.orderservice.order.adapter.out.inventory.InventoryApi.StocksResponse;
import com.klmin.commerce.orderservice.order.application.port.out.StockCheckPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * inventory-service 재고를 주문 전에 한 번에 확인한다 (ADR 0025). 조회라 다시 시도하지 않는다(짧은 타임아웃, 기본 1초).
 * <p>
 * 확인하지 못하면(타임아웃·연결 실패·5xx·응답 이상·회로 열림) 예외 대신 empty 를 돌려준다(fail-open). 주문은 받고 재고는
 * Saga 의 재고 예약이 판단한다. 건너뛴 건수는 {@code order_stock_check_skipped_total{reason}} 로 센다
 * (circuit_open: 회로가 열려 부르지 않음, error: 불렀지만 실패, disabled: 설정으로 끔)
 */
@Component
@EnableConfigurationProperties(StockCheckProperties.class)
class StockCheckHttpAdapter implements StockCheckPort {

    private static final Logger log = LoggerFactory.getLogger(StockCheckHttpAdapter.class);

    private final InventoryApi api;
    private final boolean enabled;
    private final boolean circuitBreakerEnabled;
    private final CircuitBreaker circuitBreaker;
    private final Counter skippedCircuitOpen;
    private final Counter skippedError;
    private final Counter skippedDisabled;

    StockCheckHttpAdapter(InventoryApi api, StockCheckProperties properties, MeterRegistry meterRegistry) {
        this.api = api;
        this.enabled = properties.enabled();
        this.circuitBreakerEnabled = properties.circuitBreaker().enabled();
        this.circuitBreaker = HttpClientCircuitBreakers.create(InventoryApiConfig.GROUP, properties.circuitBreaker(),
                meterRegistry);
        this.skippedCircuitOpen = skipped(meterRegistry, "circuit_open");
        this.skippedError = skipped(meterRegistry, "error");
        this.skippedDisabled = skipped(meterRegistry, "disabled");
    }

    private static Counter skipped(MeterRegistry meters, String reason) {
        return Counter.builder("order_stock_check_skipped_total").tag("reason", reason)
                .description("주문 전 재고 확인을 건너뛰고 Saga 에 맡긴 수 (ADR 0025)").register(meters);
    }

    @Override
    public Optional<Map<UUID, Long>> availableQuantities(Collection<UUID> productIds) {
        if (!enabled) {
            skippedDisabled.increment();
            return Optional.empty();
        }
        String ids = productIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        try {
            StocksResponse response = circuitBreakerEnabled
                    ? circuitBreaker.executeSupplier(() -> fetch(ids))
                    : fetch(ids);
            Map<UUID, Long> available = new HashMap<>();
            response.items().forEach(i -> available.put(i.productId(), i.available()));
            // 응답에 없는 상품은 재고 행이 없는 것과 같다(가용 0)
            productIds.forEach(id -> available.putIfAbsent(id, 0L));
            return Optional.of(available);
        } catch (CallNotPermittedException e) {
            skippedCircuitOpen.increment();
            return Optional.empty();
        } catch (RuntimeException e) {
            skippedError.increment();
            log.warn("주문 전 재고 확인 실패, 확인을 건너뛰고 Saga 에 맡김: {}", e.toString());
            return Optional.empty();
        }
    }

    private StocksResponse fetch(String ids) {
        StocksResponse response = api.findByIds(ids);
        if (response == null || response.items() == null) {
            throw new IllegalStateException("empty stock response");
        }
        return response;
    }

    CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }
}
