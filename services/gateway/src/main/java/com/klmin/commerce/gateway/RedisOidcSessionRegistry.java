package com.klmin.commerce.gateway;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.oidc.authentication.logout.OidcLogoutToken;
import org.springframework.security.oauth2.client.oidc.server.session.ReactiveOidcSessionRegistry;
import org.springframework.security.oauth2.client.oidc.session.OidcSessionInformation;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * OIDC 로그인 세션 목록 (Back-Channel Logout, ADR 0034). 어느 Gateway 세션이 어느 SSO 세션({@code sid})·사용자({@code sub})로
 * 로그인했는지를 Redis 에 둔다. 기본(메모리)은 Pod 마다 달라 다른 Pod 로 간 logout token 이 세션을 못 찾는다.
 * <ul>
 *   <li>{@code gateway:bff:oidc:session:<Gateway 세션 id>} = hash(sid, sub, iss)</li>
 *   <li>{@code gateway:bff:oidc:sid:<sid>}, {@code gateway:bff:oidc:sub:<sub>} = Gateway 세션 id 집합</li>
 * </ul>
 * 로그인 때 넣고, 세션 id 가 바뀌거나 세션이 무효화되면(Spring Security 가 부른다) 뺀다. 보존은 로그인 최대 수명.
 * 지워진 세션 id 가 집합에 남아도 그 세션을 다시 지울 뿐이라 안전하다
 */
class RedisOidcSessionRegistry implements ReactiveOidcSessionRegistry {

    static final String PREFIX = "gateway:bff:oidc:";

    private final ReactiveStringRedisTemplate redis;
    private final Duration ttl;

    RedisOidcSessionRegistry(ReactiveStringRedisTemplate redis, Duration ttl) {
        this.redis = redis;
        this.ttl = ttl;
    }

    @Override
    public Mono<Void> saveSessionInformation(OidcSessionInformation info) {
        OidcIdToken idToken = info.getPrincipal().getIdToken();
        String sessionId = info.getSessionId();
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("sub", idToken.getSubject());
        fields.put("iss", String.valueOf(idToken.getIssuer()));
        String sid = idToken.getClaimAsString("sid");
        if (sid != null) {
            fields.put("sid", sid);
        }
        Mono<Void> session = redis.opsForHash().putAll(sessionKey(sessionId), fields)
                .then(redis.expire(sessionKey(sessionId), ttl)).then();
        Mono<Void> bySub = add(subKey(idToken.getSubject()), sessionId);
        Mono<Void> bySid = sid == null ? Mono.empty() : add(sidKey(sid), sessionId);
        return session.then(bySub).then(bySid);
    }

    @Override
    public Mono<OidcSessionInformation> removeSessionInformation(String clientSessionId) {
        return load(clientSessionId).flatMap(entry -> forget(entry).thenReturn(entry.information()));
    }

    /**
     * logout token 에 맞는 세션을 목록에서 빼고 돌려준다. {@code sid} 가 있으면 그 SSO 세션의 것 중 {@code sub} 가 같은 것,
     * 없으면 그 사용자의 것 모두. {@code iss} 도 같아야 한다
     */
    @Override
    public Flux<OidcSessionInformation> removeSessionInformation(OidcLogoutToken token) {
        String sid = token.getSessionId();
        String set = sid != null ? sidKey(sid) : subKey(token.getSubject());
        if (sid == null && token.getSubject() == null) {
            return Flux.empty();
        }
        String issuer = String.valueOf(token.getIssuer());
        return redis.opsForSet().members(set)
                .flatMap(this::load)
                .filter(entry -> entry.issuer().equals(issuer)
                        && (token.getSubject() == null || entry.subject().equals(token.getSubject()))
                        && (sid == null || sid.equals(entry.sid())))
                .concatMap(entry -> forget(entry).thenReturn(entry.information()));
    }

    private Mono<Void> add(String key, String sessionId) {
        return redis.opsForSet().add(key, sessionId).then(redis.expire(key, ttl)).then();
    }

    private Mono<Entry> load(String sessionId) {
        return redis.<String, String>opsForHash().entries(sessionKey(sessionId))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .filter(fields -> fields.containsKey("sub") && fields.containsKey("iss"))
                .map(fields -> new Entry(sessionId, fields.get("sid"), fields.get("sub"), fields.get("iss")));
    }

    private Mono<Void> forget(Entry entry) {
        Mono<Void> session = redis.delete(sessionKey(entry.sessionId())).then();
        Mono<Void> bySub = redis.opsForSet().remove(subKey(entry.subject()), entry.sessionId()).then();
        Mono<Void> bySid = entry.sid() == null ? Mono.empty()
                : redis.opsForSet().remove(sidKey(entry.sid()), entry.sessionId()).then();
        return session.then(bySub).then(bySid);
    }

    private static String sessionKey(String sessionId) {
        return PREFIX + "session:" + sessionId;
    }

    private static String sidKey(String sid) {
        return PREFIX + "sid:" + sid;
    }

    private static String subKey(String sub) {
        return PREFIX + "sub:" + sub;
    }

    private record Entry(String sessionId, String sid, String subject, String issuer) {

        /**
         * 목록에 둔 값으로 다시 만든 세션 정보. 원래 ID token 원문·CSRF 값은 두지 않는다: 지우는 쪽
         * ({@link BackChannelSessionDeleter})은 세션 id 만 쓰고, 세션 id 가 바뀔 때는 이 값으로 다시 넣는다
         */
        OidcSessionInformation information() {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", subject);
            claims.put("iss", issuer);
            if (sid != null) {
                claims.put("sid", sid);
            }
            OidcUser user = new DefaultOidcUser(AuthorityUtils.NO_AUTHORITIES,
                    new OidcIdToken("registry", null, null, claims));
            return new OidcSessionInformation(Objects.requireNonNull(sessionId), Map.of(), user);
        }
    }
}
