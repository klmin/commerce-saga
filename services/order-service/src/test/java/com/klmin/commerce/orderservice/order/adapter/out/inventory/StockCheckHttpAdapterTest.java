package com.klmin.commerce.orderservice.order.adapter.out.inventory;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * inventory-service 를 JDK HttpServer 로 흉내 내 주문 전 재고 확인을 본다 (ADR 0025). 확인하지 못하면(5xx·타임아웃·
 * 연결 실패·회로 열림) 예외가 아니라 empty(= 건너뛰고 Saga 에 맡김)이고, 건너뛴 이유를 센다
 */
class StockCheckHttpAdapterTest {

    private final AtomicReference<String> query = new AtomicReference<>();
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private AnnotationConfigApplicationContext context;

    private String start(int status, String body, long delayMillis) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/stocks", exchange -> {
            requests.incrementAndGet();
            query.set(exchange.getRequestURI().getQuery());
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://localhost:" + server.getAddress().getPort();
    }

    private StockCheckHttpAdapter adapter(String baseUrl, Duration timeout, int minimumCalls, boolean enabled) {
        context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of(
                "spring.http.serviceclient.inventory.base-url=" + baseUrl,
                "spring.http.serviceclient.inventory.connect-timeout=" + timeout.toMillis() + "ms",
                "spring.http.serviceclient.inventory.read-timeout=" + timeout.toMillis() + "ms",
                "order.stock-check.enabled=" + enabled,
                "order.stock-check.circuit-breaker.sliding-window-size=" + Math.max(minimumCalls, 2),
                "order.stock-check.circuit-breaker.minimum-number-of-calls=" + minimumCalls,
                "order.stock-check.circuit-breaker.wait-duration-in-open-state=1m").applyTo(context);
        context.register(Wiring.class);
        context.refresh();
        return context.getBean(StockCheckHttpAdapter.class);
    }

    private StockCheckHttpAdapter adapter(String baseUrl) {
        return adapter(baseUrl, Duration.ofSeconds(2), 10, true);
    }

    private double skipped(String reason) {
        return context.getBean(MeterRegistry.class).get("order_stock_check_skipped_total").tag("reason", reason)
                .counter().count();
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({HttpClientAutoConfiguration.class, ImperativeHttpClientAutoConfiguration.class,
            HttpServiceClientPropertiesAutoConfiguration.class, RestClientAutoConfiguration.class,
            HttpServiceClientAutoConfiguration.class})
    @Import({InventoryApiConfig.class, StockCheckHttpAdapter.class})
    static class Wiring {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (context != null) {
            context.close();
        }
    }

    // 한 번에 묻고, 응답에 없는 상품은 재고 행이 없는 것과 같다(0)
    @Test
    void readsAvailable_missingIsZero() throws Exception {
        var adapter = adapter(start(200, """
                {"items":[{"productId":"%s","available":7,"reserved":3}]}""".formatted(pid(1)), 0));

        assertThat(adapter.availableQuantities(List.of(pid(1), pid(2)))).contains(Map.of(pid(1), 7L, pid(2), 0L));
        assertThat(query.get()).isEqualTo("ids=" + pid(1) + "," + pid(2));
    }

    @Test
    void serverError_isSkipped_notThrown() throws Exception {
        var adapter = adapter(start(500, "{}", 0));

        assertThat(adapter.availableQuantities(List.of(pid(1)))).isEmpty();
        assertThat(skipped("error")).isEqualTo(1);
    }

    @Test
    void slowResponse_isSkipped_withinTimeout() throws Exception {
        var adapter = adapter(start(200, "{\"items\":[]}", 2_000), Duration.ofMillis(300), 10, true);

        long start = System.nanoTime();
        assertThat(adapter.availableQuantities(List.of(pid(1)))).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1_500));
    }

    @Test
    void connectionRefused_isSkipped() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        var adapter = adapter("http://localhost:" + port);

        assertThat(adapter.availableQuantities(List.of(pid(1)))).isEmpty();
        assertThat(skipped("error")).isEqualTo(1);
    }

    // 실패가 이어지면 회로가 열리고, 열린 동안은 inventory 를 부르지 않고 바로 건너뛴다
    @Test
    void repeatedFailures_openCircuit_andSkipWithoutCalling() throws Exception {
        var adapter = adapter(start(500, "{}", 0), Duration.ofSeconds(2), 2, true);

        adapter.availableQuantities(List.of(pid(1)));
        adapter.availableQuantities(List.of(pid(1)));
        assertThat(adapter.circuitState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThat(adapter.availableQuantities(List.of(pid(1)))).isEmpty();
        assertThat(requests).hasValue(2);
        assertThat(skipped("circuit_open")).isEqualTo(1);
    }

    @Test
    void disabled_skipsWithoutCalling() throws Exception {
        var adapter = adapter(start(200, "{\"items\":[]}", 0), Duration.ofSeconds(2), 10, false);

        assertThat(adapter.availableQuantities(List.of(pid(1)))).isEmpty();
        assertThat(requests).hasValue(0);
        assertThat(skipped("disabled")).isEqualTo(1);
    }
}
