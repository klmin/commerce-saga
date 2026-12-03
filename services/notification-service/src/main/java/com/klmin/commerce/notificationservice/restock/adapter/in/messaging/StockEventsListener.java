package com.klmin.commerce.notificationservice.restock.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.StockAvailabilityChanged;
import com.klmin.commerce.notificationservice.NonRetryableMessageException;
import com.klmin.commerce.notificationservice.restock.application.port.in.ApplyStockAvailabilityUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * inventory.events 구독 (ADR 0026). search 와 같은 이벤트의 두 번째 소비자다. 발행자(inventory)는 이 서비스를 모른다.
 * <p>
 * 이벤트 토픽 규칙: 관심 없는 타입은 건너뛰고, {@code type} 헤더가 없거나 비면 DLT. 본문·키가 계약과 맞지 않으면 재시도하지 않고
 * DLT 로 보존한다. DB 장애는 복구될 때까지 재시도(KafkaErrorHandlingConfig). 멱등은 상품별 읽기 모델의 version 비교가 맡는다
 */
@Component
class StockEventsListener {

    private static final Logger log = LoggerFactory.getLogger(StockEventsListener.class);

    private final ApplyStockAvailabilityUseCase useCase;
    private final JsonMapper json;

    StockEventsListener(ApplyStockAvailabilityUseCase useCase, JsonMapper json) {
        this.useCase = useCase;
        this.json = json;
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        String type = header(record, MessageHeaders.TYPE);
        if (type == null || type.isBlank()) {
            throw new NonRetryableMessageException("type header missing: " + describe(record));
        }
        if (!StockAvailabilityChanged.TYPE.equals(type)) {
            log.debug("관심 없는 재고 이벤트 건너뜀: {} ({})", type, describe(record));
            return;
        }
        StockAvailabilityChanged event = record.value() == null ? null
                : json.readValue(record.value(), StockAvailabilityChanged.class);
        // 본문이 없거나 JSON null 이면 읽은 결과가 null 이다. 다시 받아도 같으므로 DLT
        if (event == null) {
            throw new NonRetryableMessageException("empty payload: " + describe(record));
        }
        if (event.productId() == null || !event.productId().toString().equals(record.key())) {
            throw new NonRetryableMessageException("key " + record.key() + " != productId " + event.productId()
                    + ": " + describe(record));
        }
        if (event.version() < 1) {
            throw new NonRetryableMessageException("version must be positive: " + describe(record));
        }
        useCase.apply(event.productId(), event.inStock(), event.version());
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String describe(ConsumerRecord<?, ?> record) {
        return "topic=" + record.topic() + ", partition=" + record.partition() + ", offset=" + record.offset();
    }
}
