package com.klmin.commerce.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 스케줄러 relay 설정 ({@code outbox.relay.*}).
 *
 * @param enabled     true 면 스케줄러 relay 로 보낸다. 기본(false)은 Debezium relay 모드로, {@link OutboxWriter} 가
 *                    outbox 행을 같은 트랜잭션에서 넣고 바로 지운다 (커넥터를 등록하기 전의 쓰기는 롤백된다)
 * @param fixedDelay  한 번 발행을 마친 뒤 다음 조회까지 쉬는 시간
 * @param batchSize   한 번에 가져와 발행할 최대 행 수
 * @param sendTimeout Kafka ack 를 기다리는 최대 시간
 */
@ConfigurationProperties("outbox.relay")
public record OutboxRelayProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("200ms") Duration fixedDelay,
        @DefaultValue("100") int batchSize,
        @DefaultValue("10s") Duration sendTimeout) {}
