package com.klmin.commerce.gateway;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 하루 방문자 수 (ADR 0048). 날짜(한국 시간)마다 HyperLogLog 하나 {@code gateway:visitors:<날짜>}: 방문자 목록을 만들지
 * 않고 중복을 뺀 수만 어림한다(표준 오차 0.81%, 키 하나 최대 12KB)
 */
@Component
class DailyVisitors {

    static final String PREFIX = "gateway:visitors:";

    /** 하루의 경계 */
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    /** 지난해 같은 날과 비교할 수 있게 1년 남짓 */
    static final Duration RETENTION = Duration.ofDays(400);

    private final ReactiveStringRedisTemplate redis;
    private final Clock clock;

    @Autowired
    DailyVisitors(ReactiveStringRedisTemplate redis) {
        this(redis, Clock.systemUTC());
    }

    DailyVisitors(ReactiveStringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** 오늘 방문자로 센다. 같은 id 는 하루에 한 번만 세어진다 */
    Mono<Void> record(String visitorId) {
        String key = key(today());
        return redis.opsForHyperLogLog()
                .add(key, visitorId)
                .then(redis.expire(key, RETENTION))
                .then();
    }

    /** 오늘까지 {@code days} 일, 오래된 날부터. 방문이 없던 날은 0 */
    Mono<List<Day>> recent(int days) {
        LocalDate first = today().minusDays(days - 1L);
        return Flux.range(0, days)
                .map(first::plusDays)
                .flatMapSequential(
                        date -> redis.opsForHyperLogLog().size(key(date)).map(count -> new Day(date, count)))
                .collectList();
    }

    /** 오늘이 끝날 때까지 남은 시간 (1초 이상) */
    Duration untilTomorrow() {
        ZonedDateTime now = clock.instant().atZone(ZONE);
        Duration left = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(ZONE));
        return Duration.ofSeconds(Math.max(1, left.toSeconds()));
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }

    private static String key(LocalDate date) {
        return PREFIX + date;
    }

    record Day(LocalDate date, long visitors) {}
}
