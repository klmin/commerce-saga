package com.klmin.commerce.gateway;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.session.ReactiveSessionRepository;
import org.springframework.session.Session;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** {@link SingleFlightAuthorizedClientManager} 가 쓰는 Redis 쪽 구현 (ADR 0031) */
final class BffRefreshStores {

    private BffRefreshStores() {
    }

    /**
     * Spring Session 저장소(Redis)에서 세션을 다시 읽어 인가된 클라이언트를 꺼낸다. 요청이 처음 읽은 세션 사본에는 다른 요청이
     * 그 뒤에 저장한 새 토큰이 없다. 속성 이름은 {@link WebSessionServerOAuth2AuthorizedClientRepository} 가 쓰는 것과 같다
     * (바뀌면 {@code BffRefreshStoresTest} 가 깨진다)
     */
    static final class SessionStore implements SingleFlightAuthorizedClientManager.StoredAuthorizedClients {

        static final String ATTRIBUTE = WebSessionServerOAuth2AuthorizedClientRepository.class.getName()
                + ".AUTHORIZED_CLIENTS";

        private final ReactiveSessionRepository<? extends Session> sessions;

        SessionStore(ReactiveSessionRepository<? extends Session> sessions) {
            this.sessions = sessions;
        }

        @Override
        public Mono<OAuth2AuthorizedClient> load(String sessionId, String registrationId) {
            return sessions.findById(sessionId).mapNotNull(session -> {
                Map<String, OAuth2AuthorizedClient> clients = session.getAttribute(ATTRIBUTE);
                return clients == null ? null : clients.get(registrationId);
            });
        }
    }

    /** {@code gateway:bff:refresh-lock:<세션 id>:<클라이언트>} = 잠근 요청의 임의 값, 만료 있음. 제 값일 때만 지운다 */
    static final class RedisLock implements SingleFlightAuthorizedClientManager.RefreshLock {

        static final String PREFIX = "gateway:bff:refresh-lock:";
        private static final RedisScript<Long> RELEASE = RedisScript.of("""
                if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) end
                return 0
                """, Long.class);

        private final ReactiveStringRedisTemplate redis;

        RedisLock(ReactiveStringRedisTemplate redis) {
            this.redis = redis;
        }

        @Override
        public Mono<Boolean> tryAcquire(String key, String owner, Duration ttl) {
            return redis.opsForValue().setIfAbsent(PREFIX + key, owner, ttl);
        }

        @Override
        public Mono<Void> release(String key, String owner) {
            return redis.execute(RELEASE, List.of(PREFIX + key), List.of(owner)).then();
        }
    }
}
