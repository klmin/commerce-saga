package com.klmin.commerce.authservice.auth.application.port.out;

import java.time.Duration;
import java.util.Optional;

/** 창마다 정해진 횟수만 허용한다 (Redis, 첫 사용부터 세는 fixed window) */
public interface RateLimitPort {

    /** 한 번 쓴다. 넘으면 다시 할 수 있을 때까지 남은 시간 */
    Optional<Duration> acquire(String key, int limit, Duration window);

    void reset(String key);
}
