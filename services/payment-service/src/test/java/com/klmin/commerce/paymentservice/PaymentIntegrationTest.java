package com.klmin.commerce.paymentservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.Pay;
import com.klmin.commerce.contract.payment.PaymentApproved;
import com.klmin.commerce.contract.payment.PaymentFailed;
import com.klmin.commerce.paymentservice.payment.application.port.in.GetPaymentQuery;
import com.klmin.commerce.paymentservice.payment.application.port.in.GetPaymentUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.in.PaymentFaultUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.in.PaymentFaultUseCase.Mode;
import com.klmin.commerce.paymentservice.payment.application.port.in.PaymentFaultUseCase.Settings;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** payment.command(Pay) -> 가짜 PG -> 결과 기록 -> outbox -> relay -> payment.reply */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class PaymentIntegrationTest {

    static final UUID USER_1 = UUID.fromString("01900000-0000-7000-8001-000000000001");
    static final UUID USER_2 = UUID.fromString("01900000-0000-7000-8001-000000000002");

    @Autowired
    GetPaymentUseCase getPaymentUseCase;

    @Autowired
    PaymentFaultUseCase paymentFaultUseCase;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    // 테스트에서 order-service 역할로 커맨드를 보낼 때만 쓴다
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    private Consumer<String, String> replyConsumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        paymentFaultUseCase.change(new Settings(Mode.APPROVE, 0));
        replyConsumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        replyConsumer.subscribe(List.of(Topics.PAYMENT_REPLY));
    }

    @AfterEach
    void close() {
        replyConsumer.close();
        paymentFaultUseCase.change(new Settings(Mode.APPROVE, 0));
    }

    @Test
    void pay_approved_andDuplicateRepliesSamePayment() {
        UUID orderId = UUID.randomUUID();

        send(new Pay(orderId, USER_1, 5_000L));
        send(new Pay(orderId, USER_1, 5_000L));

        List<ConsumerRecord<String, String>> replies = awaitReplies(orderId, 2);
        assertThat(replies).allMatch(r -> PaymentApproved.TYPE.equals(type(r)));
        UUID paymentId = getPaymentUseCase.getPayment(new GetPaymentQuery(orderId, USER_1)).id();
        assertThat(replies).allMatch(r ->
                paymentId.equals(json.readValue(r.value(), PaymentApproved.class).paymentId()));
    }

    @Test
    void pay_declinedByFaultInjection_repliesFailed() {
        paymentFaultUseCase.change(new Settings(Mode.DECLINE, 0));
        UUID orderId = UUID.randomUUID();

        send(new Pay(orderId, USER_2, 3_000L));

        ConsumerRecord<String, String> reply = awaitReplies(orderId, 1).getFirst();
        assertThat(type(reply)).isEqualTo(PaymentFailed.TYPE);
        assertThat(getPaymentUseCase.getPayment(new GetPaymentQuery(orderId, USER_2)).status().name())
                .isEqualTo("DECLINED");
    }

    // ADR 0022: PG 결과를 몰라(UNKNOWN) 보정에서 나가는 응답도 Pay 를 보낸 쪽과 같은 trace 에 남는다
    @Test
    void reconciledReply_staysInThePayTrace() {
        // PG 클라이언트 타임아웃(3초)보다 늦게 승인 → UNKNOWN → 보정이 PG 조회로 승인을 확정하고 응답한다
        paymentFaultUseCase.change(new Settings(Mode.DELAY, 4_000));
        UUID orderId = UUID.randomUUID();
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";

        send(new Pay(orderId, USER_1, 7_000L), "00-" + traceId + "-00f067aa0ba902b7-01");

        ConsumerRecord<String, String> reply = awaitReplies(orderId, 1).getFirst();
        assertThat(type(reply)).isEqualTo(PaymentApproved.TYPE);
        assertThat(header(reply, "traceparent")).startsWith("00-" + traceId + "-");
    }

    private void send(Pay command) {
        send(command, null);
    }

    private void send(Pay command, String traceparent) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.PAYMENT_COMMAND,
                command.orderId().toString(), json.writeValueAsString(command));
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, Pay.TYPE.getBytes(StandardCharsets.UTF_8));
        if (traceparent != null) {
            record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
        }
        sendWithin(traceparent, () -> kafkaTemplate.send(record).join());
    }

    /**
     * 그 trace 를 현재 문맥으로 두고 보낸다. 테스트에도 OpenTelemetry agent 가 붙어 있어(ADR 0029) 보낼 때의 현재 문맥으로
     * 헤더 traceparent 를 다시 쓴다. outbox relay 가 저장한 문맥을 현재로 두고 보내는 것과 같다
     */
    private static void sendWithin(String traceparent, Runnable send) {
        if (traceparent == null) {
            send.run();
            return;
        }
        String[] p = traceparent.split("-");
        var parent = io.opentelemetry.api.trace.SpanContext.createFromRemoteParent(p[1], p[2],
                io.opentelemetry.api.trace.TraceFlags.getSampled(), io.opentelemetry.api.trace.TraceState.getDefault());
        try (var ignored = io.opentelemetry.context.Context.root()
                .with(io.opentelemetry.api.trace.Span.wrap(parent)).makeCurrent()) {
            send.run();
        }
    }

    private List<ConsumerRecord<String, String>> awaitReplies(UUID orderId, int count) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            replyConsumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return received.stream().filter(r -> orderId.toString().equals(r.key())).count() >= count;
        });
        return received.stream().filter(r -> orderId.toString().equals(r.key())).toList();
    }

    private static String type(ConsumerRecord<?, ?> record) {
        return header(record, MessageHeaders.TYPE);
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
