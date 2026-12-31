package com.klmin.commerce.authservice.auth.adapter.out.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class BackChannelLogoutClientTest {

    static final Instant NOW = Instant.parse("2026-12-10T01:00:00Z");
    static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000007");
    static final String ISSUER = "https://auth.example.com";

    final List<String> received = new CopyOnWriteArrayList<>();
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    RSAKey key;
    HttpServer gateway;

    @BeforeEach
    void setUp() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("auth-key").generate();
        gateway = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        gateway.createContext("/logout/connect/back-channel/", exchange -> {
            received.add(exchange.getRequestURI().getPath() + " "
                    + exchange.getRequestHeaders().getFirst("Content-Type") + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        gateway.start();
    }

    @AfterEach
    void tearDown() {
        gateway.stop(0);
    }

    @Test
    void 알릴_주소가_있는_클라이언트마다_서명한_logout_token_을_폼으로_보낸다() throws Exception {
        String base = "http://localhost:" + gateway.getAddress().getPort() + "/logout/connect/back-channel/";
        BackChannelLogoutClient client = client(Map.of(
                "gateway-web", config(base + "gateway-web"),
                "gateway-admin", config(base + "gateway-admin"),
                "no-backchannel", config(null)));

        assertThat(client.clients()).containsExactlyInAnyOrder("gateway-web", "gateway-admin");
        for (String clientId : client.clients()) {
            assertThat(client.send(clientId, USER, "sid-1")).isTrue();
        }

        assertThat(received).hasSize(2);
        for (String request : received) {
            String clientId = request.substring("/logout/connect/back-channel/".length(), request.indexOf(' '));
            assertThat(request).contains(" application/x-www-form-urlencoded");
            String token = URLDecoder.decode(
                    request.substring(request.indexOf("logout_token=") + "logout_token=".length()),
                    StandardCharsets.UTF_8);
            SignedJWT jwt = SignedJWT.parse(token);
            assertThat(jwt.verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();
            // OIDC Back-Channel Logout 2.4: typ, events, sid·sub, nonce 없음
            assertThat(jwt.getHeader().getType()).isEqualTo(new JOSEObjectType("logout+jwt"));
            assertThat(jwt.getHeader().getKeyID()).isEqualTo("auth-key");
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            assertThat(claims.getIssuer()).isEqualTo(ISSUER);
            assertThat(claims.getAudience()).containsExactly(clientId);
            assertThat(claims.getSubject()).isEqualTo(USER.toString());
            assertThat(claims.getStringClaim("sid")).isEqualTo("sid-1");
            assertThat(claims.getJSONObjectClaim("events")).containsOnlyKeys(BackChannelLogoutClient.EVENT);
            assertThat(claims.getJWTID()).isNotBlank();
            assertThat(claims.getIssueTime().toInstant()).isEqualTo(NOW);
            assertThat(claims.getExpirationTime().toInstant()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
            assertThat(claims.getClaims()).doesNotContainKey("nonce");
        }
        assertThat(meters.get("auth.backchannel.logout").tag("result", "ok").counters())
                .hasSize(2);
    }

    @Test
    void sid_가_없으면_sub_만_보낸다() throws Exception {
        String uri = "http://localhost:" + gateway.getAddress().getPort() + "/logout/connect/back-channel/gateway-web";
        client(Map.of("gateway-web", config(uri))).send("gateway-web", USER, null);

        String token = URLDecoder.decode(received.getFirst().replaceAll(".*logout_token=", ""), StandardCharsets.UTF_8);
        JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo(USER.toString());
        assertThat(claims.getClaims()).doesNotContainKey("sid");
    }

    @Test
    void Gateway_가_답하지_않아도_예외를_던지지_않고_실패로_센다() {
        gateway.stop(0);
        String uri = "http://localhost:" + gateway.getAddress().getPort() + "/logout/connect/back-channel/gateway-web";

        assertThat(client(Map.of("gateway-web", config(uri))).send("gateway-web", USER, "sid-1"))
                .isFalse();

        assertThat(meters.get("auth.backchannel.logout")
                        .tag("client", "gateway-web")
                        .tag("result", "failed")
                        .counter()
                        .count())
                .isEqualTo(1);
    }

    @Test
    void 설정에서_빠진_클라이언트는_보낼_곳이_없으니_끝난_것으로_본다() {
        assertThat(client(Map.of()).send("gone", USER, "sid-1")).isTrue();
        assertThat(received).isEmpty();
    }

    private BackChannelLogoutClient client(Map<String, OAuthClientProperties.Client> clients) {
        OAuthClientProperties properties = new OAuthClientProperties(
                new LinkedHashMap<>(clients), Duration.ofMinutes(15), Duration.ofDays(14), null);
        return new BackChannelLogoutClient(
                properties,
                new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key))),
                ISSUER,
                Clock.fixed(NOW, ZoneOffset.UTC),
                meters,
                Duration.ofSeconds(1),
                Duration.ofSeconds(2));
    }

    private static OAuthClientProperties.Client config(String backchannelLogoutUri) {
        return new OAuthClientProperties.Client(
                true,
                List.of("https://example.com/cb"),
                List.of(),
                "http://gateway:8000/bff/jwks",
                backchannelLogoutUri);
    }
}
