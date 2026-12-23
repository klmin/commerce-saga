package com.klmin.commerce.authservice.auth.adapter.out.redis;

import com.klmin.commerce.authservice.auth.application.port.out.EmailCodePort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/** 인증 코드 {@code auth:email-code:<용도>:<이메일>} = hash {hash, tries}. 만료는 Redis 가 지운다 (ADR 0044) */
@Component
class RedisEmailCodeAdapter implements EmailCodePort {

    private static final RedisScript<Long> SAVE = RedisScript.of("""
            redis.call('del', KEYS[1])
            redis.call('hset', KEYS[1], 'hash', ARGV[1], 'tries', 0)
            redis.call('pexpire', KEYS[1], ARGV[2])
            return 1
            """, Long.class);

    private static final RedisScript<Long> CONSUME = RedisScript.of("""
            local hash = redis.call('hget', KEYS[1], 'hash')
            if not hash then return 0 end
            if hash == ARGV[1] then
              redis.call('del', KEYS[1])
              return 1
            end
            if redis.call('hincrby', KEYS[1], 'tries', 1) >= tonumber(ARGV[2]) then redis.call('del', KEYS[1]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    RedisEmailCodeAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void save(String key, String codeHash, Duration ttl) {
        redis.execute(SAVE, List.of(redisKey(key)), codeHash, Long.toString(ttl.toMillis()));
    }

    @Override
    public boolean consume(String key, String codeHash, int maxTries) {
        return Long.valueOf(1).equals(
                redis.execute(CONSUME, List.of(redisKey(key)), codeHash, Integer.toString(maxTries)));
    }

    private static String redisKey(String key) {
        return "auth:email-code:" + key;
    }
}
