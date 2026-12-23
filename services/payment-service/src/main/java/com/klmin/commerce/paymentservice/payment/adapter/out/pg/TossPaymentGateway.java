package com.klmin.commerce.paymentservice.payment.adapter.out.pg;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.klmin.commerce.paymentservice.payment.application.PaymentGatewayTimeoutException;
import com.klmin.commerce.paymentservice.payment.application.RefundRejectedException;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentGatewayPort;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 토스페이먼츠 결제 승인·조회·취소 (ADR 0043). {@code payment.gateway=toss} 일 때 가짜 PG 대신 쓴다.
 * <p>
 * 승인 결과는 지금 계약(ADR 0007)으로 나눈다.
 * <ul>
 *   <li>{@code DONE} → 승인. 거래 id 는 paymentKey</li>
 *   <li>거절 코드(4xx: 카드 거절·잔액 부족·금액 불일치 등) → 거절. 돈이 나가지 않았다</li>
 *   <li>타임아웃·연결 실패·5xx·일시 오류 코드·이미 처리됨 → 결과 모름({@link PaymentGatewayTimeoutException}) → 보정이 조회로 확정</li>
 * </ul>
 * 승인·취소는 {@code Idempotency-Key}(승인·전체 취소는 주문 id, 부분 취소는 환불 id)로 보내 같은 요청이 두 번 처리되지 않는다.
 * 조회·취소는 paymentKey 로 한다(결제위젯 키로는 주문 id 조회를 쓸 수 없을 수 있어서). 조회한 결제의 orderId 가 우리 주문과
 * 다르면 남의 결제 인증 키라 거절로 본다.
 */
@Component
@ConditionalOnProperty(name = "payment.gateway", havingValue = "toss")
@EnableConfigurationProperties(TossPaymentsProperties.class)
class TossPaymentGateway implements PaymentGatewayPort {

    private static final Logger log = LoggerFactory.getLogger(TossPaymentGateway.class);

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String CANCEL_REASON = "order cancelled";
    static final String PARTIAL_CANCEL_REASON = "partial refund ";

    // 4xx 지만 일시적이거나 이미 처리된 요청: 결과를 조회로 확정한다
    private static final Set<String> RESULT_UNKNOWN_CODES = Set.of(
            "ALREADY_PROCESSED_PAYMENT", "PROVIDER_ERROR", "ALREADY_PROCESSING_REQUEST",
            "IDEMPOTENT_REQUEST_PROCESSING", "FORBIDDEN_CONSECUTIVE_REQUEST");
    // 취소의 4xx 중 시간이 지나면 풀리는 것 (은행 점검 시간 포함)
    private static final Set<String> REFUND_RETRYABLE_CODES = Set.of(
            "PROVIDER_ERROR", "ALREADY_PROCESSING_REQUEST", "IDEMPOTENT_REQUEST_PROCESSING",
            "FORBIDDEN_CONSECUTIVE_REQUEST", "NOT_AVAILABLE_BANK");
    private static final Set<String> APPROVED_STATUSES = Set.of("DONE", "PARTIAL_CANCELED", "CANCELED");
    private static final Set<String> FAILED_STATUSES = Set.of("ABORTED", "EXPIRED");
    private static final String ALREADY_CANCELED = "ALREADY_CANCELED_PAYMENT";
    private static final String NOT_FOUND_PAYMENT = "NOT_FOUND_PAYMENT";

    private final RestClient client;

    TossPaymentGateway(TossPaymentsProperties properties) {
        properties.requireSecretKey();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build());
        requestFactory.setReadTimeout(properties.readTimeout());
        this.client = RestClient.builder()
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, basic(properties.secretKey()))
                .build();
        log.info("결제 PG: 토스페이먼츠 ({})", properties.baseUrl());
    }

    @Override
    public GatewayResult approve(UUID orderId, UUID userId, Money amount, String paymentKey) {
        if (paymentKey == null) {
            // 토스로 바꾸기 전에 만든 Pay(결제 인증 없음). 토스는 승인할 수 없고 돈도 나가지 않았다
            return GatewayResult.declined("paymentKey missing");
        }
        try {
            return client.post()
                    .uri("/v1/payments/confirm")
                    .header(IDEMPOTENCY_KEY, orderId.toString())
                    .body(new ConfirmRequest(paymentKey, orderId.toString(), amount.value()))
                    .exchange((request, response) -> confirmed(orderId, paymentKey, response), true);
        } catch (RestClientException e) {
            // 타임아웃·연결 실패·읽을 수 없는 응답: 토스가 승인했을 수 있다
            throw new PaymentGatewayTimeoutException(orderId, e.getClass().getSimpleName(), e);
        }
    }

    private GatewayResult confirmed(UUID orderId, String paymentKey, ConvertibleClientHttpResponse response)
            throws IOException {
        HttpStatusCode status = response.getStatusCode();
        if (status.is2xxSuccessful()) {
            TossPayment payment = response.bodyTo(TossPayment.class);
            if (payment != null && "DONE".equals(payment.status())) {
                return GatewayResult.approved(paymentKey);
            }
            throw new PaymentGatewayTimeoutException(orderId, "confirm status " + (payment == null ? null : payment.status()), null);
        }
        TossError error = error(response);
        // 본문을 읽지 못하면 어떤 코드였는지 모른다(이미 처리됨일 수 있다) → 조회로 확정
        if (status.is5xxServerError() || status.value() == 429 || error == TossError.UNREADABLE
                || RESULT_UNKNOWN_CODES.contains(error.code())) {
            throw new PaymentGatewayTimeoutException(orderId, status.value() + " " + error.code(), null);
        }
        return GatewayResult.declined(error.code() + ": " + error.message());
    }

    @Override
    public Optional<GatewayResult> inquire(UUID orderId, String paymentKey) {
        if (paymentKey == null) {
            return Optional.empty();
        }
        return client.get()
                .uri("/v1/payments/{paymentKey}", paymentKey)
                .exchange((request, response) -> inquired(orderId, paymentKey, response), true);
    }

    private Optional<GatewayResult> inquired(UUID orderId, String paymentKey, ConvertibleClientHttpResponse response)
            throws IOException {
        if (!response.getStatusCode().is2xxSuccessful()) {
            TossError error = error(response);
            if (NOT_FOUND_PAYMENT.equals(error.code())) {
                return Optional.empty();
            }
            // 조회 실패는 결과가 아니다. 보정이 다음 주기에 다시 조회한다
            throw new IllegalStateException("toss inquiry failed: " + response.getStatusCode().value() + " " + error.code());
        }
        TossPayment payment = response.bodyTo(TossPayment.class);
        if (payment == null) {
            throw new IllegalStateException("toss inquiry: empty body");
        }
        if (!orderId.toString().equals(payment.orderId())) {
            return Optional.of(GatewayResult.declined("paymentKey belongs to another order"));
        }
        if (APPROVED_STATUSES.contains(payment.status())) {
            return Optional.of(GatewayResult.approved(paymentKey));
        }
        if (FAILED_STATUSES.contains(payment.status())) {
            return Optional.of(GatewayResult.declined("toss status " + payment.status()));
        }
        return Optional.empty(); // READY·IN_PROGRESS 등: 아직 확정되지 않음
    }

    @Override
    public void refund(UUID orderId, String transactionId, int attempt) {
        cancel(orderId, transactionId, idempotencyKey(orderId, attempt), new CancelRequest(CANCEL_REASON, null));
    }

    /**
     * 취소 사유에 환불 id 를 남기고, 보내기 전에 토스의 취소 내역에서 그 id 를 찾는다. 멱등 키는 15일·같은 API 키 안에서만
     * 중복을 막으므로, 성공했는데 기록하지 못한 부분 환불을 오래 뒤나 키를 바꾼 뒤, 또는 다음 시도(다른 멱등 키)로 다시 보내도
     * 두 번 환불되지 않게. (전체 취소는 다시 보내도 {@code ALREADY_CANCELED_PAYMENT} 라 두 번 환불되지 않는다)
     */
    @Override
    public void refundPartially(UUID orderId, String transactionId, UUID refundId, Money amount, int attempt) {
        String reason = PARTIAL_CANCEL_REASON + refundId;
        if (alreadyCancelled(orderId, transactionId, reason)) {
            log.info("토스 부분 취소가 이미 있음, 다시 보내지 않음 (orderId={}, refundId={})", orderId, refundId);
            return;
        }
        cancel(orderId, transactionId, idempotencyKey(refundId, attempt), new CancelRequest(reason, amount.value()));
    }

    private static String idempotencyKey(UUID id, int attempt) {
        return attempt == 0 ? id.toString() : id + "-" + attempt;
    }

    private boolean alreadyCancelled(UUID orderId, String paymentKey, String reason) {
        requireTransactionId(orderId, paymentKey);
        TossPayment payment = client.get()
                .uri("/v1/payments/{paymentKey}", paymentKey)
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw refundFailure(orderId, "inquiry before cancel", response.getStatusCode(), error(response));
                    }
                    return response.bodyTo(TossPayment.class);
                }, true);
        return payment != null && payment.cancels() != null
                && payment.cancels().stream().anyMatch(c -> reason.equals(c.cancelReason()));
    }

    private void cancel(UUID orderId, String paymentKey, String idempotencyKey, CancelRequest body) {
        requireTransactionId(orderId, paymentKey);
        client.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .header(IDEMPOTENCY_KEY, idempotencyKey)
                .body(body)
                .exchange((request, response) -> {
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return null;
                    }
                    TossError error = error(response);
                    if (ALREADY_CANCELED.equals(error.code())) {
                        return null;
                    }
                    throw refundFailure(orderId, "cancel", response.getStatusCode(), error);
                }, true);
    }

    // 거래 id 가 없으면 몇 번을 불러도 취소할 수 없다
    private static void requireTransactionId(UUID orderId, String paymentKey) {
        if (paymentKey == null) {
            throw new RefundRejectedException(orderId, "transactionId missing");
        }
    }

    /**
     * 환불 실패를 나눈다 (ADR 0045). 일시 오류는 보정이 다음 주기에 같은 멱등 키로 다시 부르고(타임아웃·연결 실패는
     * RestClient 예외 그대로라 역시 다시 부른다), 그 밖의 4xx 는 다시 보내도 같으므로 영구 거절
     */
    private static RuntimeException refundFailure(UUID orderId, String step, HttpStatusCode status, TossError error) {
        String detail = "toss " + step + " failed: " + status.value() + " " + error.code();
        boolean temporary = !status.is4xxClientError() || status.value() == 408 || status.value() == 429
                || error == TossError.UNREADABLE || REFUND_RETRYABLE_CODES.contains(error.code());
        return temporary ? new IllegalStateException(detail)
                : new RefundRejectedException(orderId, detail + ": " + error.message());
    }

    private static TossError error(ConvertibleClientHttpResponse response) {
        try {
            TossError error = response.bodyTo(TossError.class);
            return error == null || error.code() == null ? TossError.UNREADABLE : error;
        } catch (RestClientException e) {
            return TossError.UNREADABLE;
        }
    }

    private static String basic(String secretKey) {
        // 시크릿 키를 사용자 이름으로, 비밀번호는 비운다(콜론 필수)
        return "Basic " + Base64.getEncoder().encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
    }

    record ConfirmRequest(String paymentKey, String orderId, long amount) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL) // 전체 취소는 cancelAmount 를 보내지 않는다
    record CancelRequest(String cancelReason, Long cancelAmount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TossPayment(String paymentKey, String orderId, String status, List<TossCancel> cancels) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TossCancel(String cancelReason, Long cancelAmount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TossError(String code, String message) {

        static final TossError UNREADABLE = new TossError("UNREADABLE_ERROR", null);
    }
}
