package com.klmin.commerce.authservice.auth.adapter.out.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

/** 시작할 때 설정의 클라이언트를 DB 에 맞추는 규칙 (설계 문서 6절, private_key_jwt 는 ADR 0033) */
class RegisteredClientSyncTest {

    private static final String JWKS = "http://gateway:8000/bff/jwks";

    private final InMemoryClients repository = new InMemoryClients();

    @Test
    void 없으면_시크릿_없이_private_key_jwt_로_등록하고_같은_설정으로_다시_돌면_바꾸지_않는다() {
        RegisteredClientSync sync = sync(config("http://localhost:5173/login/oauth2/code/gateway-web"));

        sync.sync("gateway-web", config("http://localhost:5173/login/oauth2/code/gateway-web"));
        RegisteredClient saved = repository.findByClientId("gateway-web");
        assertThat(saved.getId()).isEqualTo("gateway-web");
        assertThat(saved.getClientSecret()).isNull();
        assertThat(saved.getClientAuthenticationMethods()).containsExactly(ClientAuthenticationMethod.PRIVATE_KEY_JWT);
        assertThat(saved.getClientSettings().getJwkSetUrl()).isEqualTo(JWKS);
        assertThat(saved.getClientSettings().getTokenEndpointAuthenticationSigningAlgorithm())
                .isEqualTo(SignatureAlgorithm.RS256);
        assertThat(saved.getClientSettings().isRequireProofKey()).isTrue();
        assertThat(saved.getClientSettings().isRequireAuthorizationConsent()).isFalse();
        // refresh token 은 갱신마다 바꾼다 (ADR 0031)
        assertThat(saved.getTokenSettings().isReuseRefreshTokens()).isFalse();

        sync.sync("gateway-web", config("http://localhost:5173/login/oauth2/code/gateway-web"));
        assertThat(repository.saves).isEqualTo(1);
    }

    @Test
    void 예전_시크릿_방식으로_저장된_클라이언트는_시크릿을_지우고_private_key_jwt_로_바꾼다() {
        repository.save(RegisteredClient.withId("gateway-web")
                .clientId("gateway-web")
                .clientSecret("{bcrypt}old-hash")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost:5173/cb")
                .build());
        Instant issuedAt = repository.findByClientId("gateway-web").getClientIdIssuedAt();

        sync(config("http://localhost:5173/cb")).sync("gateway-web", config("http://localhost:5173/cb"));
        RegisteredClient migrated = repository.findByClientId("gateway-web");
        assertThat(migrated.getClientSecret()).isNull();
        assertThat(migrated.getClientAuthenticationMethods())
                .containsExactly(ClientAuthenticationMethod.PRIVATE_KEY_JWT);
        assertThat(migrated.getClientIdIssuedAt()).isEqualTo(issuedAt);
    }

    @Test
    void redirect_URI_나_JWKS_주소가_바뀌면_갱신한다() {
        RegisteredClientSync sync = sync(config("http://localhost:5173/cb"));
        sync.sync("gateway-web", config("http://localhost:5173/cb"));

        sync.sync("gateway-web", config("https://example.com/login/oauth2/code/gateway-web"));
        assertThat(repository.findByClientId("gateway-web").getRedirectUris())
                .containsExactly("https://example.com/login/oauth2/code/gateway-web");

        sync.sync(
                "gateway-web",
                new OAuthClientProperties.Client(
                        true,
                        List.of("https://example.com/login/oauth2/code/gateway-web"),
                        List.of("http://localhost:5173/"),
                        "http://gateway-2:8000/bff/jwks",
                        null));
        assertThat(repository.findByClientId("gateway-web").getClientSettings().getJwkSetUrl())
                .isEqualTo("http://gateway-2:8000/bff/jwks");
        assertThat(repository.saves).isEqualTo(3);
    }

    @Test
    void redirect_URI_나_JWKS_주소가_없으면_기동_실패() {
        RegisteredClientSync sync = sync(config());
        assertThatThrownBy(() -> sync.sync("gateway-web", config())).isInstanceOf(IllegalStateException.class);
        OAuthClientProperties.Client noJwks =
                new OAuthClientProperties.Client(true, List.of("http://localhost:5173/cb"), List.of(), " ", null);
        assertThatThrownBy(() -> sync.sync("gateway-web", noJwks))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GATEWAY_CLIENT_JWKS_URL");
    }

    @Test
    void 꺼진_클라이언트는_등록하지_않고_로그아웃도_알리지_않는다() throws Exception {
        OAuthClientProperties.Client off = new OAuthClientProperties.Client(
                false,
                List.of("https://chart.example/cb"),
                List.of(),
                "https://chart.example/jwks",
                "https://chart.example/logout");
        OAuthClientProperties properties = new OAuthClientProperties(
                Map.of("gateway-web", config("http://localhost:5173/cb"), "chartline", off),
                Duration.ofMinutes(15),
                Duration.ofDays(14),
                null);

        new RegisteredClientSync(repository, properties, Clock.systemUTC()).run(null);

        assertThat(properties.clients()).containsOnlyKeys("gateway-web");
        assertThat(repository.findByClientId("gateway-web")).isNotNull();
        assertThat(repository.findByClientId("chartline")).isNull();
    }

    private RegisteredClientSync sync(OAuthClientProperties.Client client) {
        OAuthClientProperties properties = new OAuthClientProperties(
                Map.of("gateway-web", client), Duration.ofMinutes(15), Duration.ofDays(14), null);
        return new RegisteredClientSync(repository, properties, Clock.systemUTC());
    }

    private static OAuthClientProperties.Client config(String... redirectUris) {
        return new OAuthClientProperties.Client(
                true, List.of(redirectUris), List.of("http://localhost:5173/"), JWKS, null);
    }

    private static final class InMemoryClients implements RegisteredClientRepository {

        private final Map<String, RegisteredClient> byId = new HashMap<>();
        private int saves;

        @Override
        public void save(RegisteredClient client) {
            byId.put(client.getId(), client);
            saves++;
        }

        @Override
        public RegisteredClient findById(String id) {
            return byId.get(id);
        }

        @Override
        public RegisteredClient findByClientId(String clientId) {
            return byId.values().stream()
                    .filter(c -> c.getClientId().equals(clientId))
                    .findFirst()
                    .orElse(null);
        }
    }
}
