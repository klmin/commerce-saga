package com.klmin.commerce.gateway;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 같은 BFF 세션의 access token 갱신을 하나로 묶는다 (ADR 0031).
 * <p>
 * refresh token 은 갱신마다 바뀐다(SAS 회전). 화면은 API 를 한 번에 여러 개 부르고 Gateway 는 여러 대라, 토큰이 끝날 때 같은 세션의
 * 요청 여럿이 같은 refresh token 으로 동시에 갱신하면 먼저 간 하나만 성공하고 나머지는 {@code invalid_grant} 다. 그러면
 * {@link RefreshFailureFilter} 가 세션을 끝내 사용자가 로그아웃된다. 게다가 SAS 는 이미 바뀐 토큰이 오면 탈취로 보고 그 로그인을
 * 끊는다. 그래서:
 * <ol>
 *   <li>세션의 토큰이 아직 쓸 만하면(만료 {@code clockSkew} 전) 그대로 쓴다. 대부분의 요청은 여기서 끝난다</li>
 *   <li>갱신이 필요하면 세션·클라이언트 단위 Redis 잠금을 잡는다(인스턴스 사이). 잡은 요청은 저장소의 세션을 다시 읽어
 *       그새 다른 요청이 갱신했으면 그 토큰을 쓰고, 아니면 갱신한 뒤 세션을 바로 저장하고 잠금을 푼다</li>
 *   <li>잠금을 못 잡은 요청은 저장소의 세션을 짧게 다시 읽으며 기다리다 토큰이 바뀌면 그것을 쓴다</li>
 * </ol>
 * 기다리다 시간이 다 되거나 잠금 저장소(Redis)가 안 되면 예전처럼 그냥 갱신한다(실패하면 401, 다시 로그인).
 * "바뀌었는지"는 토큰 값(access·refresh)으로 본다: 새 토큰도 수명이 {@code clockSkew} 보다 짧으면 "곧 끝남"이라 만료로는
 * 판단할 수 없다
 */
final class SingleFlightAuthorizedClientManager implements ReactiveOAuth2AuthorizedClientManager {

    private static final Logger log = LoggerFactory.getLogger(SingleFlightAuthorizedClientManager.class);

    /** 저장소에 있는 세션의 인가된 클라이언트를 (요청이 들고 있는 세션 사본이 아니라) 지금 값으로 읽는다 */
    interface StoredAuthorizedClients {
        Mono<OAuth2AuthorizedClient> load(String sessionId, String registrationId);
    }

    /** 인스턴스 사이 잠금. 키는 세션·클라이언트, 값은 잠근 요청의 임의 토큰(제 것만 푼다) */
    interface RefreshLock {
        Mono<Boolean> tryAcquire(String key, String owner, Duration ttl);

        Mono<Void> release(String key, String owner);
    }

    record Settings(Duration clockSkew, Duration lockTtl, Duration waitTimeout, Duration pollInterval) {
    }

    private final ReactiveOAuth2AuthorizedClientManager delegate;
    private final ServerOAuth2AuthorizedClientRepository authorizedClients;
    private final StoredAuthorizedClients stored;
    private final RefreshLock lock;
    private final Settings settings;
    private final Clock clock;
    private final MeterRegistry meters;

    SingleFlightAuthorizedClientManager(ReactiveOAuth2AuthorizedClientManager delegate,
                                        ServerOAuth2AuthorizedClientRepository authorizedClients,
                                        StoredAuthorizedClients stored, RefreshLock lock, Settings settings,
                                        Clock clock, MeterRegistry meters) {
        this.delegate = delegate;
        this.authorizedClients = authorizedClients;
        this.stored = stored;
        this.lock = lock;
        this.settings = settings;
        this.clock = clock;
        this.meters = meters;
    }

    @Override
    public Mono<OAuth2AuthorizedClient> authorize(OAuth2AuthorizeRequest request) {
        if (request.getAuthorizedClient() != null) {
            return delegate.authorize(request);
        }
        return currentExchange(request).flatMap(exchange -> exchange.isEmpty()
                ? delegate.authorize(request)
                : authorizeIn(request, exchange.get()));
    }

    private static Mono<Optional<ServerWebExchange>> currentExchange(OAuth2AuthorizeRequest request) {
        ServerWebExchange exchange = request.getAttribute(ServerWebExchange.class.getName());
        if (exchange != null) {
            return Mono.just(Optional.of(exchange));
        }
        return Mono.deferContextual(context -> Mono.just(context.<ServerWebExchange>getOrEmpty(ServerWebExchange.class)));
    }

    private Mono<OAuth2AuthorizedClient> authorizeIn(OAuth2AuthorizeRequest request, ServerWebExchange exchange) {
        return authorizedClients.<OAuth2AuthorizedClient>loadAuthorizedClient(
                        request.getClientRegistrationId(), request.getPrincipal(), exchange)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(current -> current.filter(this::needsRefresh)
                        .map(stale -> refreshOnce(request, exchange, stale))
                        .orElseGet(() -> delegate.authorize(request)));
    }

    /** {@code RefreshTokenReactiveOAuth2AuthorizedClientProvider} 와 같은 판단(같은 clockSkew) */
    boolean needsRefresh(OAuth2AuthorizedClient client) {
        OAuth2AccessToken token = client.getAccessToken();
        return client.getRefreshToken() != null && token.getExpiresAt() != null
                && clock.instant().isAfter(token.getExpiresAt().minus(settings.clockSkew()));
    }

    private Mono<OAuth2AuthorizedClient> refreshOnce(OAuth2AuthorizeRequest request, ServerWebExchange exchange,
                                                     OAuth2AuthorizedClient stale) {
        String owner = UUID.randomUUID().toString();
        return exchange.getSession().flatMap(session -> {
            String key = session.getId() + ":" + request.getClientRegistrationId();
            return lock.tryAcquire(key, owner, settings.lockTtl())
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.of(false))
                    .onErrorResume(e -> {
                        log.warn("갱신 잠금을 잡지 못해 잠금 없이 갱신한다: {}", e.toString());
                        return Mono.just(Optional.empty());
                    })
                    .flatMap(acquired -> {
                        if (acquired.isEmpty()) {
                            count("lock_unavailable");
                            return delegate.authorize(request);
                        }
                        if (acquired.get()) {
                            // 시작한 갱신은 요청이 끊겨도(화면 이동) 새 토큰을 세션에 저장하고 잠금을 풀 때까지 간다.
                            // SAS 가 이미 회전했는데 저장 전에 끊기면 세션에는 옛 토큰만 남아 다음 갱신이 재사용으로 걸린다.
                            // 그래서 요청 구독과 떼어 따로 끝까지 돌리고, 요청은 그 결과만 받는다(끊기면 결과만 버린다).
                            // 떨어진 구독에는 Reactor 문맥(교환)이 없으므로 교환을 요청 속성으로 넘긴다
                            OAuth2AuthorizeRequest detached = withExchange(request, exchange);
                            Mono<OAuth2AuthorizedClient> refresh = Mono.usingWhen(Mono.just(owner),
                                    o -> refreshHoldingLock(detached, session, stale),
                                    o -> release(key, o)).cache();
                            refresh.subscribe(client -> { }, e -> { });
                            return refresh;
                        }
                        return awaitOtherRefresh(request, session, stale);
                    });
        });
    }

    private static OAuth2AuthorizeRequest withExchange(OAuth2AuthorizeRequest request, ServerWebExchange exchange) {
        return OAuth2AuthorizeRequest.withClientRegistrationId(request.getClientRegistrationId())
                .principal(request.getPrincipal())
                .attributes(attributes -> {
                    attributes.putAll(request.getAttributes());
                    attributes.put(ServerWebExchange.class.getName(), exchange);
                })
                .build();
    }

    private Mono<OAuth2AuthorizedClient> refreshHoldingLock(OAuth2AuthorizeRequest request, WebSession session,
                                                            OAuth2AuthorizedClient stale) {
        // 이 요청이 세션을 읽은 뒤 잠금을 잡기 전에 다른 요청이 갱신을 끝냈을 수 있다
        return stored.load(session.getId(), request.getClientRegistrationId())
                .filter(latest -> refreshedSince(latest, stale))
                .map(this::reuse)
                .switchIfEmpty(Mono.defer(() -> delegate.authorize(request)
                        // 잠금을 풀기 전에 저장해 기다리는 요청(다른 인스턴스 포함)이 새 토큰을 읽게 한다
                        .flatMap(refreshed -> session.save().thenReturn(refreshed))
                        .doOnNext(refreshed -> count("refreshed"))));
    }

    private Mono<OAuth2AuthorizedClient> awaitOtherRefresh(OAuth2AuthorizeRequest request, WebSession session,
                                                           OAuth2AuthorizedClient stale) {
        return Flux.interval(settings.pollInterval())
                // 저장소 읽기가 간격보다 오래 걸리면 그동안의 tick 은 버린다(버리지 않으면 interval 이 OverflowException 으로 끝나 500)
                .onBackpressureDrop()
                .concatMap(tick -> stored.load(session.getId(), request.getClientRegistrationId())
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty()))
                // 바뀐 토큰, 또는 사라짐(갱신이 거절돼 지워짐·세션이 끝남)
                .filter(latest -> latest.isEmpty() || refreshedSince(latest.get(), stale))
                .next()
                .timeout(settings.waitTimeout(), Mono.fromSupplier(() -> {
                    count("wait_timeout");
                    log.warn("다른 요청의 토큰 갱신을 {} 기다렸지만 끝나지 않아 직접 갱신한다", settings.waitTimeout());
                    return Optional.empty();
                }))
                // 사라졌거나 시간이 다 됐으면 직접 갱신을 시도한다(거절되면 예전처럼 401)
                .flatMap(latest -> latest.map(client -> Mono.just(reuse(client)))
                        .orElseGet(() -> delegate.authorize(request)));
    }

    /**
     * 다른 요청이 갱신해 저장한 토큰을 이 요청에만 쓴다. 이 요청의 세션 사본에는 넣지 않는다: 사본은 응답이 끝날 때 저장되므로,
     * 그사이 또 다른 요청이 한 번 더 갱신해 저장하면 이 요청이 더 옛 토큰으로 덮어써 다음 갱신이 재사용으로 걸린다.
     * 세션 저장소에는 갱신한 요청이 이미 저장했다
     */
    private OAuth2AuthorizedClient reuse(OAuth2AuthorizedClient latest) {
        count("reused");
        return latest;
    }

    private static boolean refreshedSince(OAuth2AuthorizedClient latest, OAuth2AuthorizedClient stale) {
        return !Objects.equals(latest.getAccessToken().getTokenValue(), stale.getAccessToken().getTokenValue())
                || !Objects.equals(tokenValue(latest), tokenValue(stale));
    }

    private static String tokenValue(OAuth2AuthorizedClient client) {
        return client.getRefreshToken() == null ? null : client.getRefreshToken().getTokenValue();
    }

    private Mono<Void> release(String key, String owner) {
        return lock.release(key, owner).onErrorResume(e -> {
            log.warn("갱신 잠금을 풀지 못했다(만료로 풀린다): {}", e.toString());
            return Mono.empty();
        });
    }

    private void count(String result) {
        meters.counter("gateway.bff.token.refresh", "result", result).increment();
    }
}
