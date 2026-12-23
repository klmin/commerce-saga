package com.klmin.commerce.authservice.auth.adapter.out.redis;

import com.klmin.commerce.authservice.auth.application.port.out.RateLimitPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** 횟수 제한 {@code auth:rate:<key>}. 넘은 요청은 세지 않아 창이 늘어나지 않는다 */
@Component
class RedisRateLimitAdapter implements RateLimitPort {

    /** 허용이면 -1, 넘으면 남은 시간(ms) */
    private static final RedisScript<Long> ACQUIRE = RedisScript.of("""
            local used = tonumber(redis.call('get', KEYS[1]) or '0')
            if used >= tonumber(ARGV[1]) then return math.max(redis.call('pttl', KEYS[1]), 1) end
            if redis.call('incr', KEYS[1]) == 1 then redis.call('pexpire', KEYS[1], ARGV[2]) end
            return -1
            """, Long.class);

    private final StringRedisTemplate redis;

    RedisRateLimitAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Optional<Duration> acquire(String key, int limit, Duration window) {
        Long wait = redis.execute(ACQUIRE, List.of(redisKey(key)), Integer.toString(limit),
                Long.toString(window.toMillis()));
        return wait == null || wait < 0 ? Optional.empty() : Optional.of(Duration.ofMillis(wait));
    }

    @Override
    public void reset(String key) {
        redis.delete(redisKey(key));
    }

    private static String redisKey(String key) {
        return "auth:rate:" + key;
    }
}
