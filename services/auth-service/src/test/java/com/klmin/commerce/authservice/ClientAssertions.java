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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * 테스트에서 Gateway 대신 private_key_jwt 클라이언트 인증을 한다 (ADR 0033). Gateway 의 {@code /bff/jwks} 를 JDK HttpServer 로
 * 흉내 내고(등록된 클라이언트의 {@code jwk-set-url}), 같은 키로 서명한 client_assertion 을 토큰 요청에 붙인다
 */
public final class ClientAssertions {

    private static final RSAKey KEY = generate("test-gateway");
    private static final RSAKey OTHER_KEY = generate("test-gateway");
    private static final HttpServer JWKS = serve();

    /** 테스트 속성에 넣는 값. 클래스가 처음 쓰일 때 서버가 뜬다 */
    public static final String JWK_SET_URL = "http://localhost:" + JWKS.getAddress().getPort() + "/bff/jwks";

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
            server.setExecutor(null);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
