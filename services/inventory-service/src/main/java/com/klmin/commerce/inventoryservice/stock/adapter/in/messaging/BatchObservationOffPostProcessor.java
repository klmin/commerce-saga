package com.klmin.commerce.inventoryservice.stock.adapter.in.messaging;

import org.springframework.kafka.config.ContainerPostProcessor;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * 재고 커맨드 배치 리스너 컨테이너의 observation(리스너 타이머)을 끈다 (ADR 0027).
 * <p>
 * Spring Kafka 는 배치 리스너 호출 전체를 observation 하나로 잰다. 레코드마다 직접 여는 observation 과 겹쳐 두 번 재지 않게
 * 끈다. 레코드 observation·처리 span 은 {@link InventoryCommandBatchListener} 가 커맨드마다 연다
 */
@Component(BatchObservationOffPostProcessor.NAME)
class BatchObservationOffPostProcessor
        implements ContainerPostProcessor<String, String, AbstractMessageListenerContainer<String, String>> {

    static final String NAME = "inventoryCommandBatchObservationOff";

    @Override
    public void postProcess(AbstractMessageListenerContainer<String, String> container) {
        container.getContainerProperties().setObservationEnabled(false);
    }
}
