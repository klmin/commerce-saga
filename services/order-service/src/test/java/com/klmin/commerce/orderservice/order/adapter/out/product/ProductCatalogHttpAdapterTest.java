package com.klmin.commerce.orderservice.order.adapter.out.product;

import com.sun.net.httpserver.HttpServer;
import com.klmin.commerce.orderservice.order.application.ProductCatalogUnavailableException;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort.CatalogProduct;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** product-service 를 JDK HttpServer 로 흉내 내 응답·오류·타임아웃·연결 거절 재시도를 본다 */
class ProductCatalogHttpAdapterTest {

    private static final String ONE_ITEM = """
            {"items":[{"id":"01900000-0000-7000-8000-000000000001","name":"키보드","description":"","price":39000,"onSale":true}]}
            """;

    private final AtomicReference<String> query = new AtomicReference<>();
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;

    private HttpServer start(int port, int status, String body, long delayMillis) throws IOException {
        HttpServer started = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        started.createContext("/products", exchange -> {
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
        started.start();
        return started;
    }

    private ProductCatalogHttpAdapter adapter(int status, String body, long delayMillis) throws IOException {
        server = start(0, status, body, delayMillis);
        // 타임아웃을 보는 테스트(지연 응답)만 짧게. 나머지는 첫 호출의 JVM·Jackson 준비 시간이 타임아웃에 걸리지 않게 넉넉히
        Duration timeout = delayMillis > 0 ? Duration.ofMillis(300) : Duration.ofSeconds(2);
        return adapter("http://localhost:" + server.getAddress().getPort(), timeout, 2, Duration.ofMillis(50));
    }

    private static ProductCatalogHttpAdapter adapter(String baseUrl, int connectRetries, Duration interval) {
        return adapter(baseUrl, Duration.ofSeconds(2), connectRetries, interval);
    }

    private static ProductCatalogHttpAdapter adapter(String baseUrl, Duration timeout, int connectRetries,
                                                     Duration interval) {
        return new ProductCatalogHttpAdapter(RestClient.builder(),
                new ProductCatalogProperties(baseUrl, timeout, connectRetries, interval));
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void readsCurrentPrices() throws Exception {
        var adapter = adapter(200, """
                {"items":[{"id":"01900000-0000-7000-8000-000000000001","name":"키보드","description":"","price":39000,"onSale":true},
                          {"id":"01900000-0000-7000-8000-000000000002","name":"마우스","description":"","price":25000,"onSale":false}]}
                """, 0);

        List<CatalogProduct> products = adapter.findByIds(List.of(pid(1), pid(2), pid(3)));

        assertThat(query.get()).isEqualTo("ids=" + pid(1) + "," + pid(2) + "," + pid(3));
        assertThat(products).containsExactly(new CatalogProduct(pid(1), "키보드", 39_000, true),
                new CatalogProduct(pid(2), "마우스", 25_000, false));
    }

    // 5xx 는 서버에 닿은 요청이라 다시 시도하지 않는다 (fail-fast, ADR 0016)
    @Test
    void serverError_isUnavailable_withoutRetry() throws Exception {
        var adapter = adapter(500, "{}", 0);

        assertThatThrownBy(() -> adapter.findByIds(List.of(pid(1))))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        assertThat(requests).hasValue(1);
    }

    // 응답 타임아웃도 다시 시도하지 않는다
    @Test
    void slowResponse_timesOut_withoutRetry() throws Exception {
        var adapter = adapter(200, "{\"items\":[]}", 2_000);

        long start = System.nanoTime();
        assertThatThrownBy(() -> adapter.findByIds(List.of(pid(1))))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1_500));
        assertThat(requests).hasValue(1);
    }

    // 롤링 중 포트를 아직 열지 않은 새 컨테이너: 첫 연결이 거절되고, 간격 뒤 다시 시도해 성공한다
    @Test
    void connectionRefusedFirst_thenRetrySucceeds() throws Exception {
        int port = freePort();
        CompletableFuture<HttpServer> late = CompletableFuture.supplyAsync(() -> {
            try {
                Thread.sleep(150);
                return start(port, 200, ONE_ITEM, 0);
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        var adapter = adapter("http://localhost:" + port, 5, Duration.ofMillis(100));

        try {
            assertThat(adapter.findByIds(List.of(pid(1))))
                    .containsExactly(new CatalogProduct(pid(1), "키보드", 39_000, true));
        } finally {
            server = late.get(5, TimeUnit.SECONDS);
        }
        assertThat(requests).hasValue(1);
    }

    // 끝까지 거절되면 connect-retries 번 다시 시도한 뒤 503 (간격만큼 기다렸다)
    @Test
    void connectionRefused_untilRetriesRunOut_isUnavailable() throws Exception {
        var adapter = adapter("http://localhost:" + freePort(), 2, Duration.ofMillis(100));

        long start = System.nanoTime();
        assertThatThrownBy(() -> adapter.findByIds(List.of(pid(1))))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(200));
    }

    @Test
    void connectionRefused_withoutRetries_isUnavailableAtOnce() throws Exception {
        var adapter = adapter("http://localhost:" + freePort(), 0, Duration.ofSeconds(5));

        long start = System.nanoTime();
        assertThatThrownBy(() -> adapter.findByIds(List.of(pid(1))))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    // 연결 타임아웃은 JDK 가 ConnectException 을 원인으로 달아 오지만 타임아웃이라 다시 시도하지 않는다
    @Test
    void onlyRefusedConnections_areRetryable() {
        HttpConnectTimeoutException connectTimeout = new HttpConnectTimeoutException("HTTP connect timed out");
        connectTimeout.initCause(new ConnectException("HTTP connect timed out"));

        assertThat(ProductCatalogHttpAdapter.isConnectionRefused(
                new ResourceAccessException("refused", new ConnectException("Connection refused")))).isTrue();
        assertThat(ProductCatalogHttpAdapter.isConnectionRefused(
                new ResourceAccessException("connect timeout", connectTimeout))).isFalse();
        assertThat(ProductCatalogHttpAdapter.isConnectionRefused(
                new ResourceAccessException("read timeout", new HttpTimeoutException("request timed out")))).isFalse();
        assertThat(ProductCatalogHttpAdapter.isConnectionRefused(
                new ResourceAccessException("io", new IOException("reset")))).isFalse();
    }
}
