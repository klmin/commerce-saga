package com.klmin.commerce.searchservice.common.config;

import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import com.klmin.commerce.searchservice.common.error.NonRetryableMessageException;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;

/**
 * 리스너 오류 처리.
 * <ul>
 *   <li>일시 오류(DB 장애 등): 복구될 때까지 재시도한다 (0.5초부터 2배씩, 최대 30초 간격, 횟수 무제한).
 *       Spring Kafka 기본값(10회 후 건너뜀)이면 장애가 길어질 때 정상 메시지가 유실된다</li>
 *   <li>재시도해도 결과가 같은 오류(JSON 파싱 실패, 본문 없음, 필수 값 누락): 원본 메시지를
 *       {@code <토픽>.DLT} 로 옮긴 뒤 다음 메시지로 넘어간다. 파티션을 무한히 막지 않으면서 원본은 보존한다.
 *       DLT 발행이 실패하면 오프셋을 커밋하지 않고 다시 시도한다</li>
 * </ul>
 * DLT 는 원본을 그대로 옮기는 인프라 처리라 outbox 를 거치지 않는다 (보낼 비즈니스 변경이 없다).
 * 지연 retry 토픽은 같은 주문(키)의 메시지 순서를 깨므로 쓰지 않는다. DLT 조회·재처리는 scripts/dlt.sh (ADR 0012).
 */
@Configuration(proxyBeanMethods = false)
class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    static final String DLT_SUFFIX = ".DLT";

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        // 파티션을 -1 로 두면 원본 키(상품 id)로 파티션이 정해진다
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, -1));
        ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
        backOff.setMaxInterval(30_000L);
        // DLT 로 옮길 때 어느 메시지가 왜 갔는지 남긴다 (DLT 헤더에도 있지만 서비스 로그만으로 알 수 있게)
        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            log.warn("재시도하지 않을 오류라 DLT 로 옮김: {}-{}@{} key={}", record.topic(), record.partition(),
                    record.offset(), record.key(), ex);
            recoverer.accept(record, ex);
        }, backOff);
        // DomainValidationException: CDC 행이 검색 읽기 모델 규칙에 맞지 않음 (다시 받아도 같다)
        handler.addNotRetryableExceptions(JacksonException.class, NonRetryableMessageException.class,
                DomainValidationException.class);
        return handler;
    }
}
