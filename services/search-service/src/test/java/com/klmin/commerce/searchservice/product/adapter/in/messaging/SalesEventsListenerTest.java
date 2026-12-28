package com.klmin.commerce.searchservice.product.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.searchservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductSalesUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** sales.events(ProductSalesChanged) → 판매 수량 반영. 이벤트 토픽 규칙: 관심 없는 타입은 건너뛰고, type 없으면 DLT */
class SalesEventsListenerTest {

    private static final String P1 = "01900000-0000-7000-8000-000000000001";
    private static final String EVENT = """
            {"productId":"01900000-0000-7000-8000-000000000001","quantity":4,"version":3,"occurredAt":"2026-12-03T00:00:00Z"}""";

    private final List<List<Object>> applied = new ArrayList<>();
    private boolean nextResult = true;
    private final ApplyProductSalesUseCase useCase = (productId, quantity, version) -> {
        applied.add(List.of(productId.toString(), quantity, version));
        return nextResult;
    };
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final SalesEventsListener listener =
            new SalesEventsListener(useCase, JsonMapper.builder().build(), meters);

    private static ConsumerRecord<String, String> record(String key, String value, String type) {
        ConsumerRecord<String, String> r = new ConsumerRecord<>(Topics.SALES_EVENTS, 0, 3L, key, value);
        r.headers()
                .add(new RecordHeader(
                        MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        if (type != null) {
            r.headers().add(new RecordHeader(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8)));
        }
        return r;
    }

    @Test
    void event_becomesCommand() {
        listener.onMessage(record(P1, EVENT, "ProductSalesChanged"));

        assertThat(applied).containsExactly(List.of(P1, 4L, 3L));
        assertThat(meters.get("search_sales_indexed_total")
                        .tag("result", "applied")
                        .counter()
                        .count())
                .isEqualTo(1);
    }

    @Test
    void sameOrOlderVersion_countsAsSkipped() {
        nextResult = false;

        listener.onMessage(record(P1, EVENT, "ProductSalesChanged"));

        assertThat(meters.get("search_sales_indexed_total")
                        .tag("result", "skipped")
                        .counter()
                        .count())
                .isEqualTo(1);
    }

    // 이벤트 토픽은 소비자가 여럿이라 관심 없는 타입은 건너뛴다
    @Test
    void otherType_isSkipped() {
        listener.onMessage(record(P1, "{}", "ReviewWritten"));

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
        assertThatThrownBy(() -> listener.onMessage(
                        record("01900000-0000-7000-8000-000000000002", EVENT, "ProductSalesChanged")))
                .isInstanceOf(NonRetryableMessageException.class);
        for (String[] bad :
                new String[][] {{"\"version\":3", "\"version\":0"}, {"\"quantity\":4", "\"quantity\":-1"}}) {
            assertThatThrownBy(
                            () -> listener.onMessage(record(P1, EVENT.replace(bad[0], bad[1]), "ProductSalesChanged")))
                    .isInstanceOf(NonRetryableMessageException.class);
        }
        assertThatThrownBy(() -> listener.onMessage(record(P1, null, "ProductSalesChanged")))
                .isInstanceOf(NonRetryableMessageException.class);
        // JSON null 리터럴: 읽으면 null 이라 NPE 로 무한 재시도하지 않고 DLT
        assertThatThrownBy(() -> listener.onMessage(record(P1, "null", "ProductSalesChanged")))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(P1, "{not json", "ProductSalesChanged")))
                .isInstanceOf(JacksonException.class);
        assertThat(applied).isEmpty();
    }
}
