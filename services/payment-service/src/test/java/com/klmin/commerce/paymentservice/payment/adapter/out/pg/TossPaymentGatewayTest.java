package com.klmin.commerce.paymentservice.payment.adapter.out.pg;

import com.klmin.commerce.paymentservice.payment.application.RefundRejectedException;
import com.klmin.commerce.paymentservice.payment.application.PaymentGatewayTimeoutException;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentGatewayPort.GatewayResult;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * 토스 API 를 JDK HttpServer 로 흉내 내 요청 형태(인증·멱등 키·본문)와 응답 분류(승인·거절·결과 모름)를 본다 (ADR 0043)
 */
class TossPaymentGatewayTest {

    private static final String SECRET = "test_sk_dummy";
    private static final UUID ORDER = UUID.fromString("01900000-0000-7000-8000-0000000000a1");
    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");
    private static final String KEY = "tgen_20261221_pk";

    private final AtomicReference<Recorded> last = new AtomicReference<>();
    private final List<Recorded> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String body = "{}";
    private volatile long delayMillis;
    private HttpServer server;
    private TossPaymentGateway gateway;

    record Recorded(String method, String path, String authorization, String idempotencyKey, String body) {
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/payments", exchange -> {
            Recorded recorded = new Recorded(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst(TossPaymentGateway.IDEMPOTENCY_KEY),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            last.set(recorded);
            requests.add(recorded);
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
        gateway = new TossPaymentGateway(new TossPaymentsProperties(
                URI.create("http://localhost:" + server.getAddress().getPort()), SECRET, Duration.ofSeconds(1),
                Duration.ofMillis(500)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void respond(int status, String body) {
        this.status = status;
        this.body = body;
    }

    private static String payment(String orderId, String status) {
        return """
                {"paymentKey":"%s","orderId":"%s","status":"%s","totalAmount":5000,"method":"카드"}
                """.formatted(KEY, orderId, status);
    }

    private static String error(String code) {
        return "{\"code\":\"" + code + "\",\"message\":\"메시지\"}";
    }

    private GatewayResult approve() {
        return gateway.approve(ORDER, USER, Money.of(5_000), KEY);
    }

    @Test
    void approve_sendsConfirmWithBasicAuthAndOrderIdempotencyKey_andDoneIsApproved() {
        respond(200, payment(ORDER.toString(), "DONE"));

        assertThat(approve()).isEqualTo(GatewayResult.approved(KEY));

        Recorded request = last.get();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/v1/payments/confirm");
        assertThat(request.authorization()).isEqualTo(
                "Basic " + Base64.getEncoder().encodeToString((SECRET + ":").getBytes(StandardCharsets.UTF_8)));
        assertThat(request.idempotencyKey()).isEqualTo(ORDER.toString());
        assertThat(request.body()).contains("\"paymentKey\":\"" + KEY + "\"", "\"orderId\":\"" + ORDER + "\"",
                "\"amount\":5000");
    }

    @Test
    void approve_withoutPaymentKey_isDeclinedWithoutCallingToss() {
        assertThat(gateway.approve(ORDER, USER, Money.of(5_000), null).approved()).isFalse();
        assertThat(last.get()).isNull();
    }

    @Test
    void approve_rejectCode_isDeclinedWithCode() {
        respond(403, error("REJECT_CARD_COMPANY"));

        GatewayResult result = approve();

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).startsWith("REJECT_CARD_COMPANY");
    }

    @Test
    void approve_serverError_transientCode_alreadyProcessed_tooMany_areUnknown() {
        for (var response : new String[][]{{"500", "FAILED_INTERNAL_SYSTEM_PROCESSING"}, {"400", "PROVIDER_ERROR"},
                {"400", "ALREADY_PROCESSED_PAYMENT"}, {"409", "IDEMPOTENT_REQUEST_PROCESSING"}, {"429", "TOO_MANY"}}) {
            respond(Integer.parseInt(response[0]), error(response[1]));
            assertThatThrownBy(this::approve).as(response[1]).isInstanceOf(PaymentGatewayTimeoutException.class);
        }
    }

    @Test
    void approve_unreadableErrorBody_onServerError_isUnknown() {
        respond(502, "<html>bad gateway</html>");

        assertThatThrownBy(this::approve).isInstanceOf(PaymentGatewayTimeoutException.class);
    }

    @Test
    void approve_unreadableErrorBody_onClientError_isUnknownNotDeclined() {
        respond(400, "{\"code\":\"ALREADY_PROC");

        assertThatThrownBy(this::approve).isInstanceOf(PaymentGatewayTimeoutException.class);
    }

    @Test
    void approve_slowResponse_isUnknown() {
        delayMillis = 1_500;
        respond(200, payment(ORDER.toString(), "DONE"));

        assertThatThrownBy(this::approve).isInstanceOf(PaymentGatewayTimeoutException.class);
    }

    @Test
    void approve_notDoneStatus_isUnknown() {
        respond(200, payment(ORDER.toString(), "IN_PROGRESS"));

        assertThatThrownBy(this::approve).isInstanceOf(PaymentGatewayTimeoutException.class);
    }

    @Test
    void inquire_byPaymentKey_mapsStatus() {
        respond(200, payment(ORDER.toString(), "DONE"));
        assertThat(gateway.inquire(ORDER, KEY)).contains(GatewayResult.approved(KEY));
        assertThat(last.get().method()).isEqualTo("GET");
        assertThat(last.get().path()).isEqualTo("/v1/payments/" + KEY);

        respond(200, payment(ORDER.toString(), "ABORTED"));
        assertThat(gateway.inquire(ORDER, KEY)).hasValueSatisfying(r -> assertThat(r.approved()).isFalse());

        respond(200, payment(ORDER.toString(), "READY"));
        assertThat(gateway.inquire(ORDER, KEY)).isEmpty();

        respond(404, error("NOT_FOUND_PAYMENT"));
        assertThat(gateway.inquire(ORDER, KEY)).isEmpty();
    }

    @Test
    void inquire_paymentOfAnotherOrder_isDeclined() {
        respond(200, payment(UUID.randomUUID().toString(), "DONE"));

        assertThat(gateway.inquire(ORDER, KEY))
                .hasValueSatisfying(r -> assertThat(r.reason()).isEqualTo("paymentKey belongs to another order"));
    }

    @Test
    void inquire_withoutPaymentKey_isEmpty_andServerError_throws() {
        assertThat(gateway.inquire(ORDER, null)).isEmpty();

        respond(500, error("FAILED_INTERNAL_SYSTEM_PROCESSING"));
        assertThatThrownBy(() -> gateway.inquire(ORDER, KEY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refund_cancelsWholePaymentWithOrderIdempotencyKey() {
        respond(200, payment(ORDER.toString(), "CANCELED"));

        gateway.refund(ORDER, KEY, 0);

        Recorded request = last.get();
        assertThat(request.path()).isEqualTo("/v1/payments/" + KEY + "/cancel");
        assertThat(request.idempotencyKey()).isEqualTo(ORDER.toString());
        assertThat(request.body()).contains("\"cancelReason\"").doesNotContain("cancelAmount");
    }

    @Test
    void refundPartially_sendsAmountWithRefundIdempotencyKey() {
        UUID refundId = UUID.randomUUID();
        respond(200, payment(ORDER.toString(), "PARTIAL_CANCELED"));

        gateway.refundPartially(ORDER, KEY, refundId, Money.of(2_000), 0);

        assertThat(requests).extracting(Recorded::method).containsExactly("GET", "POST");
        assertThat(last.get().idempotencyKey()).isEqualTo(refundId.toString());
        assertThat(last.get().body()).contains("\"cancelAmount\":2000",
                "\"cancelReason\":\"" + TossPaymentGateway.PARTIAL_CANCEL_REASON + refundId + "\"");
    }

    @Test
    void refundPartially_alreadyInTossCancels_isNotSentAgain() {
        UUID refundId = UUID.randomUUID();
        respond(200, """
                {"paymentKey":"%s","orderId":"%s","status":"PARTIAL_CANCELED",
                 "cancels":[{"cancelReason":"%s%s","cancelAmount":2000}]}
                """.formatted(KEY, ORDER, TossPaymentGateway.PARTIAL_CANCEL_REASON, refundId));

        gateway.refundPartially(ORDER, KEY, refundId, Money.of(2_000), 0);

        assertThat(requests).extracting(Recorded::method).containsExactly("GET");
    }

    @ParameterizedTest
    @CsvSource({"403,NOT_CANCELABLE_PAYMENT", "403,NOT_CANCELABLE_AMOUNT", "404,NOT_FOUND_PAYMENT", "401,UNAUTHORIZED_KEY"})
    void refund_permanentRejection_isRejected(int status, String code) {
        respond(status, error(code));

        assertThatThrownBy(() -> gateway.refund(ORDER, KEY, 0))
                .isInstanceOfSatisfying(RefundRejectedException.class, e -> assertThat(e.reason()).contains(code));
        assertThatThrownBy(() -> gateway.refundPartially(ORDER, KEY, UUID.randomUUID(), Money.of(1_000), 0))
                .isInstanceOf(RefundRejectedException.class);
    }

    @ParameterizedTest
    @CsvSource({"500,FAILED_INTERNAL_SYSTEM_PROCESSING", "429,TOO_MANY_REQUESTS", "400,PROVIDER_ERROR",
            "409,IDEMPOTENT_REQUEST_PROCESSING", "403,FORBIDDEN_CONSECUTIVE_REQUEST"})
    void refund_temporaryError_isRetriedLater(int status, String code) {
        respond(status, error(code));

        assertThatThrownBy(() -> gateway.refund(ORDER, KEY, 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refund_unreadableError_isRetriedLater() {
        respond(400, "<html>bad gateway</html>");

        assertThatThrownBy(() -> gateway.refund(ORDER, KEY, 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refund_nextAttempt_usesAnotherIdempotencyKey() {
        respond(200, payment(ORDER.toString(), "CANCELED"));

        gateway.refund(ORDER, KEY, 1);

        assertThat(last.get().idempotencyKey()).isEqualTo(ORDER + "-1");
    }

    @Test
    void refund_alreadyCanceled_isDone_otherErrorsThrowForRetry() {
        respond(400, error("ALREADY_CANCELED_PAYMENT"));
        assertThatNoException().isThrownBy(() -> gateway.refund(ORDER, KEY, 0));

        respond(500, error("FAILED_INTERNAL_SYSTEM_PROCESSING"));
        assertThatThrownBy(() -> gateway.refund(ORDER, KEY, 0)).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> gateway.refund(ORDER, null, 0)).isInstanceOf(RefundRejectedException.class);
    }

    @Test
    void properties_requireSecretKey_andHideIt() {
        assertThatThrownBy(() -> new TossPaymentGateway(new TossPaymentsProperties(URI.create("http://x"), " ",
                Duration.ofSeconds(1), Duration.ofSeconds(1)))).isInstanceOf(IllegalStateException.class);
        assertThat(new TossPaymentsProperties(URI.create("http://x"), SECRET, Duration.ofSeconds(1),
                Duration.ofSeconds(1)).toString()).doesNotContain(SECRET);
    }
}
