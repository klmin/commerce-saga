package com.klmin.commerce.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.mock.web.server.MockWebSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.session.MapSession;
import org.springframework.session.ReactiveMapSessionRepository;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

class BffRefreshStoresTest {

    @Test
    void 세션_속성_이름은_Spring_Security_저장소가_쓰는_이름과_같다() {
        MockWebSession session = new MockWebSession();
        MockServerWebExchange exchange = MockServerWebExchange.builder(MockServerHttpRequest.get("/"))
                .session(session).build();
        OAuth2AuthorizedClient client = SingleFlightAuthorizedClientManagerTest.client("at-1", "rt-1", 600);

        new WebSessionServerOAuth2AuthorizedClientRepository()
                .saveAuthorizedClient(client, new TestingAuthenticationToken("user", null), exchange).block();

        assertThat(session.getAttributes()).containsOnlyKeys(BffRefreshStores.SessionStore.ATTRIBUTE);
    }

    @Test
    void 갱신_뒤_로그인_사용자를_저장해도_세션_id_는_그대로다() {
        MockWebSession session = new MockWebSession();
        String id = session.getId();
        MockServerWebExchange exchange = MockServerWebExchange.builder(MockServerHttpRequest.get("/"))
                .session(session).build();
        org.springframework.security.core.context.SecurityContext context =
                new org.springframework.security.core.context.SecurityContextImpl(new TestingAuthenticationToken("user", null));
        RefreshedUserContextRepository repository = new RefreshedUserContextRepository();

        repository.save(exchange, context).block();

        assertThat(session.getId()).isEqualTo(id);
        assertThat(repository.load(exchange).block()).isEqualTo(context);
        repository.save(exchange, null).block();
        assertThat(repository.load(exchange).blockOptional()).isEmpty();
    }

    @Test
    void 저장소의_세션에서_클라이언트를_다시_읽는다() {
        ReactiveMapSessionRepository sessions = new ReactiveMapSessionRepository(new ConcurrentHashMap<>());
        MapSession session = new MapSession();
        Map<String, OAuth2AuthorizedClient> clients = new HashMap<>();
        clients.put("gateway-web", SingleFlightAuthorizedClientManagerTest.client("at-1", "rt-1", 600));
        session.setAttribute(BffRefreshStores.SessionStore.ATTRIBUTE, clients);
        sessions.save(session).block();

        BffRefreshStores.SessionStore store = new BffRefreshStores.SessionStore(sessions);

        assertThat(store.load(session.getId(), "gateway-web").block().getAccessToken().getTokenValue()).isEqualTo("at-1");
        assertThat(store.load(session.getId(), "gateway-admin").blockOptional()).isEmpty();
        assertThat(store.load("no-such-session", "gateway-web").blockOptional()).isEmpty();
    }
}
