package com.klmin.commerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** 날짜 경계(한국 시간)·중복·보존 (ADR 0048) */
@Testcontainers(disabledWithoutDocker = true)
class DailyVisitorsTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.4-alpine")).withExposedPorts(6379);

    private static LettuceConnectionFactory connections;
    private static ReactiveStringRedisTemplate redis;

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
        redis = new ReactiveStringRedisTemplate(connections);
    }

    @AfterAll
    static void disconnect() {
        connections.destroy();
    }

    private static DailyVisitors at(String instant) {
        return new DailyVisitors(redis, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    @Test
    void 같은_방문자는_한국_날짜마다_한_번만_센다() {
        DailyVisitors beforeMidnight = at("2026-03-01T14:59:59Z");
        DailyVisitors afterMidnight = at("2026-03-01T15:00:00Z");
        beforeMidnight.record("a").block();
        beforeMidnight.record("a").block();
        beforeMidnight.record("b").block();
        afterMidnight.record("a").block();

        List<DailyVisitors.Day> days = afterMidnight.recent(3).block();

        assertThat(days)
                .containsExactly(
                        new DailyVisitors.Day(LocalDate.of(2026, 2, 28), 0),
                        new DailyVisitors.Day(LocalDate.of(2026, 3, 1), 2),
                        new DailyVisitors.Day(LocalDate.of(2026, 3, 2), 1));
        assertThat(redis.getExpire(DailyVisitors.PREFIX + "2026-03-01").block())
                .isBetween(DailyVisitors.RETENTION.minusMinutes(5), DailyVisitors.RETENTION);
    }

    @Test
    void 쿠키는_한국_시간_자정까지() {
        assertThat(at("2026-03-01T14:00:00Z").untilTomorrow()).isEqualTo(Duration.ofHours(1));
        assertThat(at("2026-03-01T15:00:00Z").untilTomorrow()).isEqualTo(Duration.ofDays(1));
        assertThat(at("2026-03-01T14:59:59.900Z").untilTomorrow()).isEqualTo(Duration.ofSeconds(1));
    }
}
