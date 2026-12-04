package com.klmin.commerce.inventoryservice.stock.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.kafka.support.micrometer.KafkaListenerObservation;
import org.springframework.kafka.support.micrometer.KafkaListenerObservationConvention;
import org.springframework.kafka.support.micrometer.KafkaRecordReceiverContext;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * inventory.command 를 묶음으로 받는다 (ADR 0027). 한 번 poll 한 커맨드들(같은 파티션은 받은 순서)을 한 트랜잭션에서 차례로
 * 처리하고 한 번 커밋한다. 인기 상품 행의 락 안에서 커맨드마다 내던 커밋 비용을 묶음이 나눠 낸다.
 * <p>
 * 묶음 안에서 예외가 나면(확인~차감 사이 경합, 데이터 불일치, DB 일시 오류, 계약에 맞지 않는 메시지) 묶음 트랜잭션은 통째로
 * 롤백되고, 같은 묶음을 지금처럼 한 건씩(커맨드마다 트랜잭션 하나) 다시 처리한다. 한 건씩에서 실패한 레코드는
 * {@link BatchListenerFailedException} 으로 위치를 알려 지금 오류 처리(KafkaErrorHandlingConfig)가 맡는다: 앞 레코드는 커밋,
 * 일시 오류는 그 레코드부터 다시, 영구 오류는 그 레코드만 DLT. 다시 온 앞 레코드는 processed_message 로 걸러진다.
 * <p>
 * 배치 리스너에서 OpenTelemetry agent 는 묶음 전체를 span 하나(각 레코드 trace 로의 link)로 감싼다. 그 안에서 커맨드마다
 * 그 레코드의 Kafka 헤더 traceparent 를 부모로 하는 처리 span 을 직접 열어 주문 하나 = trace 하나를 지킨다(ADR 0013, 0029).
 * 컨테이너 observation(리스너 타이머)은 끄고({@link BatchObservationOffPostProcessor}) 커맨드마다 잰다
 */
@Component
class InventoryCommandBatchListener {

    private static final Logger log = LoggerFactory.getLogger(InventoryCommandBatchListener.class);

    /** observation 의 리스너 이름 (컨슈머 그룹은 바꾸지 않으려고 @KafkaListener id 는 두지 않는다) */
    static final String LISTENER_ID = "inventory-command";

    private final InventoryCommandListener handler;
    private final ProcessCommandBatchUseCase batchUseCase;
    private final ObservationRegistry observationRegistry;
    /** 리스너 타이머의 convention (등록한 것이 없으면 기본) */
    private final KafkaListenerObservationConvention convention;
    private final String groupId;
    private final Tracer tracer = GlobalOpenTelemetry.getTracer("commerce-saga");

    private static final AttributeKey<String> MESSAGING_SYSTEM = AttributeKey.stringKey("messaging.system");
    private static final AttributeKey<String> DESTINATION = AttributeKey.stringKey("messaging.destination.name");
    private static final AttributeKey<String> OPERATION = AttributeKey.stringKey("messaging.operation.type");
    private static final AttributeKey<String> CONSUMER_GROUP = AttributeKey.stringKey("messaging.consumer.group.name");
    /** agent 의 리스너 span 과 같은 이름: Tempo 에서 주문 id 로 trace 를 찾는다 */
    private static final AttributeKey<String> MESSAGE_KEY = AttributeKey.stringKey("messaging.kafka.message.key");
    /** agent 설정 capture-headers=type 과 같은 이름 */
    private static final AttributeKey<java.util.List<String>> MESSAGE_TYPE =
            AttributeKey.stringArrayKey("messaging.header.type");

    private static final TextMapGetter<ConsumerRecord<String, String>> HEADERS = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(ConsumerRecord<String, String> record) {
            return () -> java.util.Arrays.stream(record.headers().toArray()).map(Header::key).iterator();
        }

        @Override
        public String get(ConsumerRecord<String, String> record, String key) {
            Header header = record == null ? null : record.headers().lastHeader(key);
            return header == null || header.value() == null ? null
                    : new String(header.value(), StandardCharsets.UTF_8);
        }
    };

    @Autowired
    InventoryCommandBatchListener(InventoryCommandListener handler, ProcessCommandBatchUseCase batchUseCase,
                                  ObservationRegistry observationRegistry,
                                  ObjectProvider<KafkaListenerObservationConvention> convention,
                                  @Value("${spring.kafka.consumer.group-id:}") String groupId) {
        this(handler, batchUseCase, observationRegistry, convention.getIfAvailable(), groupId);
    }

    InventoryCommandBatchListener(InventoryCommandListener handler, ProcessCommandBatchUseCase batchUseCase,
                                  ObservationRegistry observationRegistry,
                                  KafkaListenerObservationConvention convention, String groupId) {
        this.handler = handler;
        this.batchUseCase = batchUseCase;
        this.observationRegistry = observationRegistry;
        this.convention = convention;
        this.groupId = groupId;
    }

    @KafkaListener(topics = Topics.INVENTORY_COMMAND, batch = "true",
            properties = "max.poll.records=${inventory.command.batch-size:100}",
            containerPostProcessor = BatchObservationOffPostProcessor.NAME)
    void onMessages(List<ConsumerRecord<String, String>> records) {
        if (records.size() > 1) {
            try {
                batchUseCase.processInOneTransaction(locksOf(records),
                        records.stream().<Runnable>map(record -> () -> observed(record)).toList());
                return;
            } catch (RuntimeException e) {
                log.info("재고 커맨드 묶음 {}건 처리 중 예외, 묶음을 되돌리고 한 건씩 다시 처리: {}", records.size(),
                        e.toString());
            }
        }
        for (int i = 0; i < records.size(); i++) {
            try {
                observed(records.get(i));
            } catch (RuntimeException e) {
                throw new BatchListenerFailedException(e.getMessage(), e, i);
            }
        }
    }

    // 묶음이 처리 전에 productId 순서로 먼저 잠글 재고 행 (여러 인스턴스의 묶음끼리 교착하지 않게)
    private ProcessCommandBatchUseCase.Locks locksOf(List<ConsumerRecord<String, String>> records) {
        Set<UUID> productIds = new HashSet<>();
        Set<UUID> orderIds = new HashSet<>();
        records.forEach(record -> handler.collectLocks(record, productIds, orderIds));
        return new ProcessCommandBatchUseCase.Locks(productIds, orderIds);
    }

    private void observed(ConsumerRecord<String, String> record) {
        Context parent = W3CTraceContextPropagator.getInstance().extract(Context.root(), record, HEADERS);
        var span = tracer.spanBuilder(record.topic() + " process")
                .setParent(parent)
                .setSpanKind(SpanKind.CONSUMER)
                .setAttribute(MESSAGING_SYSTEM, "kafka")
                .setAttribute(DESTINATION, record.topic())
                .setAttribute(OPERATION, "process")
                .setAttribute(CONSUMER_GROUP, groupId);
        if (record.key() != null) {
            span.setAttribute(MESSAGE_KEY, record.key());
        }
        String type = HEADERS.get(record, "type");
        if (type != null) {
            span.setAttribute(MESSAGE_TYPE, java.util.List.of(type));
        }
        Span started = span.startSpan();
        try (Scope ignored = parent.with(started).makeCurrent()) {
            KafkaListenerObservation.LISTENER_OBSERVATION.observation(convention,
                            KafkaListenerObservation.DefaultKafkaListenerObservationConvention.INSTANCE,
                            () -> new KafkaRecordReceiverContext(record, LISTENER_ID, null, groupId, () -> null),
                            observationRegistry)
                    .observe(() -> handler.onMessage(record));
        } catch (RuntimeException e) {
            started.recordException(e);
            started.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            started.end();
        }
    }
}
