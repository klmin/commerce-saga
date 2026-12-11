package com.klmin.commerce.authservice.common.web;

import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.RedisException;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.util.Set;

/**
 * 오류가 "Redis 를 지금 쓸 수 없음"인지 (ADR 0036 결정 2). 그렇다면 세션을 읽거나 쓰지 못한 것이라 503 으로 답한다.
 * <ul>
 *   <li>연결 실패·끊김·명령 시간 초과: Lettuce {@link RedisException}(명령 오류 응답 제외), Spring 의 {@link RedisConnectionFailureException}</li>
 *   <li>Redis 가 명령을 거절: 메모리 한도({@code OOM}, {@code noeviction}), 다시 뜨며 AOF 를 읽는 중({@code LOADING}),
 *       디스크 쓰기 실패({@code MISCONF}), 그 밖의 일시 상태({@code READONLY}·{@code MASTERDOWN}·{@code BUSY})</li>
 * </ul>
 * 그 밖의 명령 오류({@code WRONGTYPE} 등)는 코드 문제라 여기에 넣지 않는다(지금처럼 500).
 * Gateway 에도 같은 판단이 있다(서비스끼리 모듈을 공유하지 않는다)
 */
public final class RedisUnavailable {

    private static final Set<String> BUSY_REPLIES = Set.of("OOM", "LOADING", "MISCONF", "READONLY", "MASTERDOWN", "BUSY");
    private static final int MAX_DEPTH = 16;

    private RedisUnavailable() {
    }

    public static boolean matches(Throwable error) {
        Throwable t = error;
        for (int depth = 0; t != null && depth < MAX_DEPTH; depth++) {
            if (t instanceof RedisConnectionFailureException) {
                return true;
            }
            if (t instanceof RedisCommandExecutionException e) {
                return busyReply(e.getMessage());
            }
            if (t instanceof RedisException) {
                return true;
            }
            t = t.getCause() == t ? null : t.getCause();
        }
        return false;
    }

    // Redis 오류 응답은 "OOM command not allowed ..." 처럼 첫 단어가 종류다
    private static boolean busyReply(String message) {
        if (message == null) {
            return false;
        }
        int space = message.indexOf(' ');
        return BUSY_REPLIES.contains(space < 0 ? message : message.substring(0, space));
    }
}
