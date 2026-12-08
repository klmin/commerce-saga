package com.klmin.commerce.gateway;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.mock.web.server.MockWebSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SingleFlightAuthorizedClientManagerTest {

    static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");
    static final ClientRegistration REGISTRATION = ClientRegistration.withRegistrationId("gateway-web")
            .clientId("gateway-web")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://localhost/login/oauth2/code/gateway-web")
            .authorizationUri("http://as/oauth2/authorize")
            .tokenUri("http://as/oauth2/token")
            .build();
    static final Authentication USER = new TestingAuthenticationToken("user", null);

    final WebSessionServerOAuth2AuthorizedClientRepository repository = new WebSessionServerOAuth2AuthorizedClientRepository();
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    final AtomicInteger delegateCalls = new AtomicInteger();
    /** 다른 요청(다른 인스턴스)이 저장소에 남긴 세션의 클라이언트 */
    final AtomicReference<OAuth2AuthorizedClient> stored = new AtomicReference<>();
    final Map<String, String> locks = new ConcurrentHashMap<>();
    final AtomicBoolean lockBroken = new AtomicBoolean();
    final AtomicBoolean refreshRefused = new AtomicBoolean();

    MockWebSession session;
    ServerWebExchange exchange;
    Duration waitTimeout = Duration.ofSeconds(2);
    Duration refreshDelay = Duration.ZERO;
    /** 세션 저장소(Redis) 읽기 지연 */
    Duration storeDelay = Duration.ZERO;
    final AtomicInteger refreshesCompleted = new AtomicInteger();

    @BeforeEach
    void setUp() {
        session = new MockWebSession();
        exchange = MockServerWebExchange.builder(MockServerHttpRequest.get("/api/orders")).session(session).build();
    }

    SingleFlightAuthorizedClientManager manager() {
        SingleFlightAuthorizedClientManager.StoredAuthorizedClients store = (sessionId, registrationId) -> {
            assertThat(sessionId).isEqualTo(session.getId());
            assertThat(registrationId).isEqualTo("gateway-web");
            return Mono.delay(storeDelay).then(Mono.defer(() -> Mono.justOrEmpty(stored.get())));
        };
        SingleFlightAuthorizedClientManager.RefreshLock lock = new SingleFlightAuthorizedClientManager.RefreshLock() {
            @Override
            public Mono<Boolean> tryAcquire(String key, String owner, Duration ttl) {
                if (lockBroken.get()) {
                    return Mono.error(new IllegalStateException("redis down"));
                }
                return Mono.fromSupplier(() -> locks.putIfAbsent(key, owner) == null);
            }

            @Override
            public Mono<Void> release(String key, String owner) {
                return Mono.fromRunnable(() -> locks.remove(key, owner));
            }
        };
        // SAS 갱신 흉내: 새 토큰을 세션에 저장(DefaultReactiveOAuth2AuthorizedClientManager 와 같이)
        org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager delegate = request -> {
            delegateCalls.incrementAndGet();
            ServerWebExchange ex = request.getAttribute(ServerWebExchange.class.getName());
            return repository.<OAuth2AuthorizedClient>loadAuthorizedClient("gateway-web", USER, ex)
                    .flatMap(current -> {
                        if (current.getAccessToken().getExpiresAt().isAfter(NOW.plusSeconds(60))) {
                            return Mono.just(current);
                        }
                        if (refreshRefused.get()) {
                            return Mono.error(new OAuth2AuthorizationException(new OAuth2Error("invalid_grant")));
                        }
                        OAuth2AuthorizedClient refreshed = client("at-refreshed", "rt-2", 600);
                        return Mono.delay(refreshDelay)
                                .then(repository.saveAuthorizedClient(refreshed, USER, ex))
                                .thenReturn(refreshed)
                                .doOnNext(c -> refreshesCompleted.incrementAndGet());
                    });
        };
        return new SingleFlightAuthorizedClientManager(delegate, repository, store, lock,
                new SingleFlightAuthorizedClientManager.Settings(Duration.ofSeconds(60), Duration.ofSeconds(10),
                        waitTimeout, Duration.ofMillis(20)),
                Clock.fixed(NOW, ZoneOffset.UTC), meters);
    }

    @Test
    void 아직_쓸_만한_토큰이면_잠금_없이_그대로() {
        inSession(client("at-1", "rt-1", 600));

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-1");
        assertThat(delegateCalls).hasValue(1);
        assertThat(meters.getMeters()).isEmpty();
    }

    @Test
    void 곧_끝나는_토큰은_잠금을_잡고_갱신한_뒤_잠금을_푼다() {
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-refreshed");
        assertThat(delegateCalls).hasValue(1);
        assertThat(locks).isEmpty();
        assertThat(counted("refreshed")).isEqualTo(1.0);
    }

    @Test
    void 갱신_중에_요청이_끊겨도_갱신은_끝까지_가서_세션에_저장하고_잠금을_푼다() throws Exception {
        refreshDelay = Duration.ofMillis(200);
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);
        OAuth2AuthorizeRequest request = OAuth2AuthorizeRequest.withClientRegistrationId("gateway-web")
                .principal(USER).attribute(ServerWebExchange.class.getName(), exchange).build();

        // 화면 이동으로 브라우저가 요청을 끊는다
        reactor.core.Disposable call = manager().authorize(request).subscribe();
        Thread.sleep(50);
        call.dispose();

        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while ((refreshesCompleted.get() == 0 || !locks.isEmpty()) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(refreshesCompleted).hasValue(1);
        assertThat(sessionClient().getRefreshToken().getTokenValue()).isEqualTo("rt-2");
        assertThat(locks).isEmpty();
    }

    @Test
    void 잠금을_잡았는데_그새_다른_요청이_갱신했으면_그_토큰을_쓴다() {
        inSession(client("at-1", "rt-1", 30));
        stored.set(client("at-other", "rt-other", 600));

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-other");
        assertThat(delegateCalls).hasValue(0);
        // 이 요청의 세션 사본에는 넣지 않는다(응답 끝에 저장되며 더 새 토큰을 덮어쓸 수 있다)
        assertThat(sessionClient().getAccessToken().getTokenValue()).isEqualTo("at-1");
        assertThat(locks).isEmpty();
        assertThat(counted("reused")).isEqualTo(1.0);
    }

    @Test
    void 다른_요청이_갱신_중이면_기다렸다가_그_토큰을_쓴다() {
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);
        locks.put(session.getId() + ":gateway-web", "other");
        // 다른 인스턴스가 조금 뒤 갱신을 끝내고 세션을 저장한다. 새 토큰도 수명이 짧아(30초) 만료로는 구분할 수 없다
        Mono.delay(Duration.ofMillis(150)).subscribe(t -> stored.set(client("at-other", "rt-other", 30)));

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-other");
        assertThat(result.getRefreshToken().getTokenValue()).isEqualTo("rt-other");
        assertThat(delegateCalls).hasValue(0);
        assertThat(sessionClient().getRefreshToken().getTokenValue()).isEqualTo("rt-1");
        // 남의 잠금은 건드리지 않는다
        assertThat(locks).containsEntry(session.getId() + ":gateway-web", "other");
    }

    @Test
    void 저장소_읽기가_폴링_간격보다_느려도_기다렸다가_그_토큰을_쓴다() {
        // 폴링 간격 20ms, 읽기 70ms: 읽는 동안 밀린 tick 이 넘쳐 실패하지 않는다
        storeDelay = Duration.ofMillis(70);
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);
        locks.put(session.getId() + ":gateway-web", "other");
        Mono.delay(Duration.ofMillis(400)).subscribe(t -> stored.set(client("at-other", "rt-other", 30)));

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-other");
        assertThat(delegateCalls).hasValue(0);
    }

    @Test
    void 기다려도_끝나지_않으면_직접_갱신한다() {
        waitTimeout = Duration.ofMillis(200);
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);
        locks.put(session.getId() + ":gateway-web", "other");

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-refreshed");
        assertThat(delegateCalls).hasValue(1);
        assertThat(counted("wait_timeout")).isEqualTo(1.0);
    }

    @Test
    void 기다리는_사이_클라이언트가_사라지면_직접_갱신을_시도해_거절을_그대로_올린다() {
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        locks.put(session.getId() + ":gateway-web", "other");
        stored.set(null);  // 앞 요청의 갱신이 거절돼 지워졌다
        refreshRefused.set(true);

        assertThatThrownBy(this::authorize).isInstanceOf(OAuth2AuthorizationException.class);
        assertThat(delegateCalls).hasValue(1);
    }

    @Test
    void 잠금_저장소가_안_되면_잠금_없이_갱신한다() {
        inSession(client("at-1", "rt-1", 30));
        lockBroken.set(true);

        OAuth2AuthorizedClient result = authorize();

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("at-refreshed");
        assertThat(counted("lock_unavailable")).isEqualTo(1.0);
    }

    @Test
    void 갱신이_거절돼도_잠금은_푼다() {
        OAuth2AuthorizedClient stale = client("at-1", "rt-1", 30);
        inSession(stale);
        stored.set(stale);
        refreshRefused.set(true);

        assertThatThrownBy(this::authorize).isInstanceOf(OAuth2AuthorizationException.class);
        assertThat(locks).isEmpty();
    }

    @Test
    void refresh_token_이_없으면_묶지_않는다() {
        inSession(new OAuth2AuthorizedClient(REGISTRATION, "user",
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "at-1", NOW.minusSeconds(600), NOW.plusSeconds(10))));

        authorize();

        assertThat(locks).isEmpty();
        assertThat(delegateCalls).hasValue(1);
    }

    private OAuth2AuthorizedClient authorize() {
        OAuth2AuthorizeRequest request = OAuth2AuthorizeRequest.withClientRegistrationId("gateway-web")
                .principal(USER)
                .attribute(ServerWebExchange.class.getName(), exchange)
                .build();
        return manager().authorize(request).block(Duration.ofSeconds(5));
    }

    private void inSession(OAuth2AuthorizedClient client) {
        repository.saveAuthorizedClient(client, USER, exchange).block();
    }

    private OAuth2AuthorizedClient sessionClient() {
        return repository.<OAuth2AuthorizedClient>loadAuthorizedClient("gateway-web", USER, exchange).block();
    }

    private double counted(String result) {
        return meters.counter("gateway.bff.token.refresh", "result", result).count();
    }

    static OAuth2AuthorizedClient client(String accessToken, String refreshToken, long secondsLeft) {
        return new OAuth2AuthorizedClient(REGISTRATION, "user",
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, accessToken,
                        NOW.minusSeconds(600), NOW.plusSeconds(secondsLeft)),
                new OAuth2RefreshToken(refreshToken, NOW.minusSeconds(600)));
    }
}
