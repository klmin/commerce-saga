package com.klmin.commerce.authservice;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 테스트에서 Gateway 대신 private_key_jwt 클라이언트 인증을 한다 (ADR 0033). Gateway 의 {@code /bff/jwks} 를 JDK HttpServer 로
 * 흉내 내고(등록된 클라이언트의 {@code jwk-set-url}), 같은 키로 서명한 client_assertion 을 토큰 요청에 붙인다.
 * 같은 서버가 Gateway 의 Back-Channel Logout 주소도 흉내 내어 받은 logout token 을 모은다 (ADR 0034)
 */
public final class ClientAssertions {

    private static final RSAKey KEY = generate("test-gateway");
    private static final RSAKey OTHER_KEY = generate("test-gateway");
    private static final HttpServer JWKS = serve();

    private static final List<String> LOGOUT_REQUESTS = new CopyOnWriteArrayList<>();

    /** 테스트 속성에 넣는 값. 클래스가 처음 쓰일 때 서버가 뜬다 */
    public static final String JWK_SET_URL = "http://localhost:" + JWKS.getAddress().getPort() + "/bff/jwks";

    /** 클라이언트의 {@code backchannel-logout-uri} */
    public static String backChannelLogoutUri(String clientId) {
        return "http://localhost:" + JWKS.getAddress().getPort() + "/logout/connect/back-channel/" + clientId;
    }

    /** 지금까지 받은 Back-Channel Logout: (클라이언트 id, logout token) */
    public static List<Map.Entry<String, String>> logoutTokens() {
        return LOGOUT_REQUESTS.stream().map(line -> Map.entry(line.substring(0, line.indexOf(32)),
                line.substring(line.indexOf(32) + 1))).toList();
    }

    private ClientAssertions() {
    }

    /** Gateway 키로 서명한 client_assertion. aud = SAS issuer (Gateway 와 같다) */
    public static RequestPostProcessor clientAssertion(String clientId, String issuer) {
        return params(clientId, sign(KEY, clientId, issuer));
    }

    /** JWKS 에 없는 (같은 kid 의) 다른 키로 서명. 거절돼야 한다 */
    public static RequestPostProcessor forgedClientAssertion(String clientId, String issuer) {
        return params(clientId, sign(OTHER_KEY, clientId, issuer));
    }

    /** SAS 는 client_assertion 과 함께 client_id 도 요구한다(없으면 400 invalid_request). Gateway(Spring) 도 보낸다 */
    private static RequestPostProcessor params(String clientId, String assertion) {
        return request -> {
            request.addParameter("client_id", clientId);
            request.addParameter("client_assertion_type", "urn:ietf:params:oauth:client-assertion-type:jwt-bearer");
            request.addParameter("client_assertion", assertion);
            return request;
        };
    }

    private static String sign(RSAKey key, String clientId, String issuer) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(clientId).subject(clientId).audience(issuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey generate(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer serve() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/bff/jwks", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.createContext("/logout/connect/back-channel/", exchange -> {
                String client = exchange.getRequestURI().getPath().substring("/logout/connect/back-channel/".length());
                String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String token = URLDecoder.decode(form.replaceFirst("^logout_token=", ""), StandardCharsets.UTF_8);
                LOGOUT_REQUESTS.add(client + " " + token);
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.setExecutor(null);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
