package com.klmin.commerce.authservice.auth.adapter.out.oauth;

import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OIDC Back-Channel Logout 을 보낸다 (ADR 0034). {@code backchannel-logout-uri} 가 있는 클라이언트마다 logout token(JWT,
 * access·ID token 과 같은 키로 서명)을 {@code logout_token} 폼으로 한 번 보낸다. 실패는 로그와 지표로만 남긴다
 * (연결 1초·응답 2초 제한, 다시 보내지 않는다)
 */
@Component
class BackChannelLogoutClient implements BackChannelLogoutPort {

    static final String EVENT = "http://schemas.openid.net/event/backchannel-logout";
    static final Duration TOKEN_TTL = Duration.ofMinutes(2);
    private static final Logger log = LoggerFactory.getLogger(BackChannelLogoutClient.class);

    private final OAuthClientProperties properties;
    private final JwtEncoder encoder;
    private final String issuer;
    private final Clock clock;
    private final MeterRegistry meters;
    private final RestClient http;

    BackChannelLogoutClient(OAuthClientProperties properties, JwtEncoder encoder, @Value("${auth.issuer}") String issuer,
                            Clock clock, MeterRegistry meters,
                            @Value("${auth.oauth.backchannel-logout.connect-timeout:1s}") Duration connectTimeout,
                            @Value("${auth.oauth.backchannel-logout.read-timeout:2s}") Duration readTimeout) {
        this.properties = properties;
        this.encoder = encoder;
        this.issuer = issuer;
        this.clock = clock;
        this.meters = meters;
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requests.setReadTimeout(readTimeout);
        this.http = RestClient.builder().requestFactory(requests).build();
    }

    @Override
    public void loggedOut(UUID userId, String sid) {
        properties.clients().forEach((clientId, client) -> {
            if (client.backchannelLogoutUri() != null) {
                send(clientId, client.backchannelLogoutUri(), userId, sid);
            }
        });
    }

    private void send(String clientId, String uri, UUID userId, String sid) {
        String result = "ok";
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("logout_token", logoutToken(clientId, userId, sid));
            http.post().uri(uri).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            result = "failed";
            // 클라이언트 세션은 access token 이 끝나면(최대 15분) 갱신이 거절되어 끝난다
            log.warn("Back-Channel 로그아웃 전달 실패: client={} userId={} ({})", clientId, userId, e.toString());
        }
        Counter.builder("auth.backchannel.logout").description("OIDC Back-Channel Logout 전달 (ADR 0034)")
                .tag("client", clientId).tag("result", result).register(meters).increment();
    }

    String logoutToken(String clientId, UUID userId, String sid) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(clientId))
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(TOKEN_TTL))
                .id(UUID.randomUUID().toString())
                .claim("events", Map.of(EVENT, Map.of()));
        if (sid != null) {
            claims.claim("sid", sid);
        }
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("logout+jwt").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
