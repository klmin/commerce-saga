package com.klmin.commerce.inventoryservice.stock.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
 * 배치 리스너에서 Spring Kafka 는 묶음 전체를 첫 레코드의 trace 로 감싼다. 그래서 컨테이너 observation 은 끄고
 * ({@link BatchObservationOffPostProcessor}), 커맨드마다 observation 을 직접 열어 그 레코드의 Kafka 헤더 traceparent 를
 * 잇는다(주문 하나 = trace 하나, ADR 0013)
 */
@Component
class InventoryCommandBatchListener {

    private static final Logger log = LoggerFactory.getLogger(InventoryCommandBatchListener.class);

    /** observation 의 리스너 이름 (컨슈머 그룹은 바꾸지 않으려고 @KafkaListener id 는 두지 않는다) */
    static final String LISTENER_ID = "inventory-command";

    private final InventoryCommandListener handler;
    private final ProcessCommandBatchUseCase batchUseCase;
    private final ObservationRegistry observationRegistry;
    /** 컨테이너 observation 과 같은 convention(libs/outbox MessageTracingConvention: span 에 orderId·메시지 타입). 없으면 기본 */
    private final KafkaListenerObservationConvention convention;
    private final String groupId;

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
        KafkaListenerObservation.LISTENER_OBSERVATION.observation(convention,
                        KafkaListenerObservation.DefaultKafkaListenerObservationConvention.INSTANCE,
                        () -> new KafkaRecordReceiverContext(record, LISTENER_ID, null, groupId, () -> null),
                        observationRegistry)
                .observe(() -> handler.onMessage(record));
    }
}
