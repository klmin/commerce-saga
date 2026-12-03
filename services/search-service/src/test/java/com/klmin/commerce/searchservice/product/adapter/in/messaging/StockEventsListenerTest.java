package com.klmin.commerce.searchservice.product.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.searchservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyStockAvailabilityCommand;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyStockAvailabilityUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** inventory.events(StockAvailabilityChanged) → 재고 반영 커맨드. 이벤트 토픽 규칙: 관심 없는 타입은 건너뛰고, type 없으면 DLT */
class StockEventsListenerTest {

    private static final String P1 = "01900000-0000-7000-8000-000000000001";
    private static final String EVENT = """
            {"productId":"01900000-0000-7000-8000-000000000001","inStock":false,"version":3,"occurredAt":"2026-12-03T00:00:00Z"}""";

    private final List<ApplyStockAvailabilityCommand> applied = new ArrayList<>();
    private boolean nextResult = true;
    private final ApplyStockAvailabilityUseCase useCase = command -> {
        applied.add(command);
        return nextResult;
    };
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final StockEventsListener listener = new StockEventsListener(useCase, JsonMapper.builder().build(), meters);

    private static ConsumerRecord<String, String> record(String key, String value, String type) {
        ConsumerRecord<String, String> r = new ConsumerRecord<>(Topics.INVENTORY_EVENTS, 0, 3L, key, value);
        r.headers().add(new RecordHeader(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        if (type != null) {
            r.headers().add(new RecordHeader(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8)));
        }
        return r;
    }

    @Test
    void event_becomesCommand() {
        listener.onMessage(record(P1, EVENT, "StockAvailabilityChanged"));

        assertThat(applied).containsExactly(new ApplyStockAvailabilityCommand(UUID.fromString(P1), false, 3));
        assertThat(meters.get("search_stock_indexed_total").tag("result", "applied").counter().count()).isEqualTo(1);
    }

    @Test
    void sameOrOlderVersion_countsAsSkipped() {
        nextResult = false;

        listener.onMessage(record(P1, EVENT, "StockAvailabilityChanged"));

        assertThat(meters.get("search_stock_indexed_total").tag("result", "skipped").counter().count()).isEqualTo(1);
    }

    // 이벤트 토픽은 소비자가 여럿이라 관심 없는 타입은 건너뛴다
    @Test
    void otherType_isSkipped() {
        listener.onMessage(record(P1, "{}", "StockRestocked"));

        assertThat(applied).isEmpty();
    }

    @Test
    void missingOrBlankType_goesToDlt() {
        assertThatThrownBy(() -> listener.onMessage(record(P1, EVENT, null)))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(P1, EVENT, " ")))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThat(applied).isEmpty();
    }

    @Test
    void keyNotMatchingProduct_orBadVersion_orBrokenBody_goesToDlt() {
        assertThatThrownBy(() -> listener.onMessage(record("01900000-0000-7000-8000-000000000002", EVENT,
                "StockAvailabilityChanged"))).isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(P1, EVENT.replace("\"version\":3", "\"version\":0"),
                "StockAvailabilityChanged"))).isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(P1, null, "StockAvailabilityChanged")))
                .isInstanceOf(NonRetryableMessageException.class);
        // JSON null 리터럴: 읽으면 null 이라 NPE 로 무한 재시도하지 않고 DLT
        assertThatThrownBy(() -> listener.onMessage(record(P1, "null", "StockAvailabilityChanged")))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(P1, "{not json", "StockAvailabilityChanged")))
                .isInstanceOf(JacksonException.class);
        assertThat(applied).isEmpty();
    }
}
