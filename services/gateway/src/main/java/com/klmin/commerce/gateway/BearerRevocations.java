package com.klmin.commerce.gateway;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.oidc.authentication.logout.OidcLogoutToken;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.WebFilterExchange;
import org.springframework.security.web.server.authentication.logout.ServerLogoutHandler;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 로그아웃한 로그인의 Bearer access token 을 거절한다 (ADR 0038).
 * <p>
 * auth-service 가 기기를 로그아웃하면 보내는 Back-Channel Logout(ADR 0034·0035)을 받아 그 사실을 access token 수명만큼 남기고,
 * {@code Authorization: Bearer} 로 온 토큰만 확인한다. 세션(BFF) 요청은 세션을 지우면 그 안의 토큰도 사라지므로 확인하지 않는다.
 * <ul>
 *   <li>{@code sid} 있는 로그아웃(기기 하나): {@code gateway:bff:revoked:sid:<sid>} = 1. 지운 SSO 세션의 것이라 뒤의 로그인과 겹치지 않는다</li>
 *   <li>{@code sid} 없는 로그아웃(그 사용자의 모든 로그인): {@code gateway:bff:revoked:sub:<sub>} = 로그아웃 {@code iat}(초, 큰 값을 남김).
 *       토큰의 {@code iat} 가 그 이하면 거절한다. 두 시각 모두 auth-service 시계다</li>
 * </ul>
 * 보존은 access token 수명 + JWT 만료 허용 오차(60초): 서명 검증은 {@code exp} 뒤 60초까지 토큰을 받으므로({@code JwtTimestampValidator}
 * 기본값) 그보다 먼저 키가 사라지면 폐기한 토큰이 그 사이 다시 통과한다.
 * <p>
 * 남기기가 Redis 오류로 실패하면 Back-Channel 요청이 실패해 auth-service 가 다시 보낸다({@code sid} 있는 알림만, ADR 0035).
 * 확인이 Redis 오류면 통과시키지 않고 오류를 그대로 올려 503 이 된다({@link SessionStoreUnavailableHandler})
 */
class BearerRevocations {

    static final String PREFIX = "gateway:bff:revoked:";

    /** Spring Security {@code JwtTimestampValidator} 의 기본 허용 오차. Gateway 의 Bearer 검증은 이 기본값을 쓴다 */
    static final Duration JWT_CLOCK_SKEW = Duration.ofSeconds(60);

    /** 이미 있는 값보다 클 때만 바꾸고, 보존 기간은 늘 다시 건다. 늦게 닿은 예전 로그아웃이 시각을 되돌리지 않게 */
    private static final RedisScript<Long> KEEP_LATEST = RedisScript.of("""
            local current = tonumber(redis.call('GET', KEYS[1]))
            if current == nil or current < tonumber(ARGV[1]) then
              redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            else
              redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            return 1
            """, Long.class);

    private final ReactiveStringRedisTemplate redis;
    private final Duration ttl;
    private final Counter rejected;

    /** @param accessTokenTtl auth-service 의 access token 수명. 키는 여기에 {@link #JWT_CLOCK_SKEW} 를 더해 남긴다 */
    BearerRevocations(ReactiveStringRedisTemplate redis, Duration accessTokenTtl, MeterRegistry meters) {
        this.redis = redis;
        this.ttl = accessTokenTtl.plus(JWT_CLOCK_SKEW);
        this.rejected = Counter.builder("gateway.bearer.revoked")
                .description("로그아웃한 로그인이라 거절한 Bearer 요청 (ADR 0038)")
                .register(meters);
    }

    /** Back-Channel Logout 에서 세션을 지우기 전에 부른다. 실패하면 그 요청이 실패해 세션도 남는다(다시 보낸 알림에서 함께 지운다) */
    ServerLogoutHandler recorder() {
        return (WebFilterExchange exchange, Authentication authentication) ->
                authentication.getPrincipal() instanceof OidcLogoutToken token ? record(token) : Mono.empty();
    }

    /** 서명·만료를 검증한 뒤 폐기 목록을 본다. 걸리면 {@code invalid_token}(401) */
    ReactiveJwtDecoder checking(ReactiveJwtDecoder delegate) {
        return token -> delegate.decode(token).flatMap(jwt -> revoked(jwt).flatMap(revoked -> {
            if (!revoked) {
                return Mono.just(jwt);
            }
            rejected.increment();
            return Mono.error(new BadJwtException("로그아웃한 로그인의 토큰"));
        }));
    }

    Mono<Void> record(OidcLogoutToken token) {
        String sid = token.getSessionId();
        if (sid != null) {
            return redis.opsForValue().set(sidKey(sid), "1", ttl).then();
        }
        if (token.getSubject() == null || token.getIssuedAt() == null) {
            return Mono.empty();
        }
        return redis.execute(KEEP_LATEST, List.of(subKey(token.getSubject())),
                        List.of(String.valueOf(token.getIssuedAt().getEpochSecond()), String.valueOf(ttl.toSeconds())))
                .then();
    }

    Mono<Boolean> revoked(Jwt jwt) {
        String sub = jwt.getSubject();
        if (sub == null) {
            return Mono.just(false);
        }
        String sid = jwt.getClaimAsString("sid");
        // 한 번에 읽는다: [sub 로그아웃 시각, sid 폐기 표시]
        List<String> keys = sid == null ? List.of(subKey(sub)) : List.of(subKey(sub), sidKey(sid));
        return redis.opsForValue().multiGet(keys)
                .map(values -> loggedOutAfter(values.get(0), jwt.getIssuedAt())
                        || values.size() > 1 && values.get(1) != null);
    }

    private static boolean loggedOutAfter(String logoutEpochSecond, Instant issuedAt) {
        if (logoutEpochSecond == null) {
            return false;
        }
        // iat 없는 토큰은 언제 나왔는지 알 수 없으니 거절한다. 값이 숫자가 아니면(우리가 쓰지 않은 값) 확인할 수 없으니 거절한다
        if (issuedAt == null) {
            return true;
        }
        try {
            return issuedAt.getEpochSecond() <= Long.parseLong(logoutEpochSecond);
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static String sidKey(String sid) {
        return PREFIX + "sid:" + sid;
    }

    private static String subKey(String sub) {
        return PREFIX + "sub:" + sub;
    }
}
