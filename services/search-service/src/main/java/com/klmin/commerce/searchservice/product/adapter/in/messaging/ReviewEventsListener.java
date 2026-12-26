package com.klmin.commerce.searchservice.product.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.review.ProductRatingChanged;
import com.klmin.commerce.searchservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductRatingCommand;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductRatingUseCase;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * review.events 구독 (ADR 0054). 키는 상품 id, 헤더 {@code type}·{@code id}, 값은 계약 record 의 JSON.
 * <p>
 * 이벤트 토픽 규칙: 관심 없는 타입은 건너뛰고, {@code type} 헤더가 없거나 비면 DLT. 본문·키가 계약과 맞지 않으면 재시도하지 않고
 * DLT 로 보존한다. 검색 저장소 장애는 복구될 때까지 제자리 재시도(ADR 0012). 멱등은 문서의 rating_version 비교가 맡는다
 * (같은 이벤트의 재전달, 다시 보내기 스크립트의 같은 version 은 건너뜀)
 */
@Component
class ReviewEventsListener {

    private static final Logger log = LoggerFactory.getLogger(ReviewEventsListener.class);

    private final ApplyProductRatingUseCase useCase;
    private final JsonMapper json;
    private final Counter applied;
    private final Counter skipped;

    ReviewEventsListener(ApplyProductRatingUseCase useCase, JsonMapper json, MeterRegistry meters) {
        this.useCase = useCase;
        this.json = json;
        this.applied = Counter.builder("search_rating_indexed_total")
                .tag("result", "applied")
                .description("검색 색인의 평점 반영 수 (applied: 반영, skipped: 같은·옛 version 이라 건너뜀)")
                .register(meters);
        this.skipped = Counter.builder("search_rating_indexed_total")
                .tag("result", "skipped")
                .register(meters);
    }

    @KafkaListener(topics = Topics.REVIEW_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        String type = header(record, MessageHeaders.TYPE);
        if (type == null || type.isBlank()) {
            throw new NonRetryableMessageException("type header missing: " + describe(record));
        }
        if (!ProductRatingChanged.TYPE.equals(type)) {
            log.debug("관심 없는 리뷰 이벤트 건너뜀: {} ({})", type, describe(record));
            return;
        }
        if (record.value() == null) {
            throw new NonRetryableMessageException("empty payload: " + describe(record));
        }
        ProductRatingChanged event = json.readValue(record.value(), ProductRatingChanged.class);
        // 본문이 JSON null 이면 읽은 결과도 null 이다. 다시 받아도 같으므로 DLT (NPE 로 무한 재시도하지 않게)
        if (event == null) {
            throw new NonRetryableMessageException("null payload: " + describe(record));
        }
        if (event.productId() == null || !event.productId().toString().equals(record.key())) {
            throw new NonRetryableMessageException(
                    "key " + record.key() + " != productId " + event.productId() + ": " + describe(record));
        }
        if (event.version() < 1
                || event.reviews() < 0
                || event.reviews() > event.ratings()
                || event.ratingSum() < event.ratings()
                || event.ratingSum() > 5 * event.ratings()) {
            throw new NonRetryableMessageException("invalid totals: " + describe(record));
        }
        boolean done = useCase.apply(new ApplyProductRatingCommand(
                event.productId(), event.ratings(), event.ratingSum(), event.reviews(), event.version()));
        (done ? applied : skipped).increment();
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String describe(ConsumerRecord<String, String> record) {
        return record.topic() + "-" + record.partition() + "@" + record.offset() + " key=" + record.key();
    }
}
