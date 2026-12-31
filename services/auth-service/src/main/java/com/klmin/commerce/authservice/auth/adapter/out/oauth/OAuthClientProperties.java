package com.klmin.commerce.authservice.auth.adapter.out.oauth;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 고정 등록하는 OAuth 클라이언트 (ADR 0017, 설계 문서 6절). application.yml 의 {@code auth.oauth}.
 *
 * @param clients           client-id → 설정. Gateway(BFF) 의 {@code gateway-web}, {@code gateway-admin} 과 이 계정을 함께 쓰는
 *                          다른 서비스(ADR 0070). {@code enabled} 가 false 인 것은 여기서 빠진다
 * @param accessTokenTtl    access token 수명 (ADR 0008 과 같은 15분)
 * @param refreshTokenTtl   refresh token 수명 (로그인부터, 회전하지 않는다)
 * @param scriptsClient     시나리오 스크립트(curl)가 사용자 토큰을 받는 CLI 클라이언트
 */
@ConfigurationProperties("auth.oauth")
record OAuthClientProperties(
        Map<String, Client> clients, Duration accessTokenTtl, Duration refreshTokenTtl, ScriptsClient scriptsClient) {

    OAuthClientProperties {
        clients = clients == null
                ? Map.of()
                : clients.entrySet().stream()
                        .filter(client -> client.getValue().enabled())
                        .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        scriptsClient = scriptsClient == null ? new ScriptsClient(false, null) : scriptsClient;
    }

    /**
     * 시나리오 스크립트용 공개 클라이언트 {@value #ID} (후속 5-3c). 시크릿 없이 PKCE 로 인가 코드 흐름을 돌아 사용자 토큰을 받는다
     * (네이티브 앱 방식, RFC 8252). redirect URI 는 루프백이고 실제로 받지 않는다: 스크립트가 리다이렉트 주소에서 코드를 읽는다.
     * 사용자의 아이디·비밀번호가 있어야 하므로 개발용 시드 사용자가 없는 환경(EKS)에서는 끈다
     *
     * @param enabled     등록할지
     * @param redirectUri 루프백 콜백 (정확히 일치)
     */
    record ScriptsClient(boolean enabled, String redirectUri) {
        static final String ID = "scripts";
    }

    /**
     * @param enabled                등록할지. 다른 서비스는 그 서비스가 도는 환경에서만 켠다. 껐다고 이미 등록된 행을 지우지는 않는다
     * @param redirectUris           인가 코드 콜백. 등록된 정확한 값만 허용된다
     * @param postLogoutRedirectUris OIDC 로그아웃 뒤 돌아갈 주소(절대 주소, 정확히 일치)
     * @param jwkSetUrl              클라이언트 인증(private_key_jwt) 공개키를 읽을 주소 = Gateway 의 {@code /bff/jwks} 내부 주소
     *                               (ADR 0033). 공유 시크릿이 없다
     * @param backchannelLogoutUri   로그아웃을 알릴 주소(OIDC Back-Channel Logout, ADR 0034) = Gateway 의 내부 주소.
     *                               비우면 알리지 않는다
     */
    record Client(
            @DefaultValue("true") boolean enabled,
            List<String> redirectUris,
            List<String> postLogoutRedirectUris,
            String jwkSetUrl,
            String backchannelLogoutUri) {

        Client {
            redirectUris = clean(redirectUris);
            postLogoutRedirectUris = clean(postLogoutRedirectUris);
            jwkSetUrl = jwkSetUrl == null ? null : jwkSetUrl.strip();
            backchannelLogoutUri = backchannelLogoutUri == null || backchannelLogoutUri.isBlank()
                    ? null
                    : backchannelLogoutUri.strip();
        }

        private static List<String> clean(List<String> values) {
            return values == null
                    ? List.of()
                    : values.stream()
                            .map(String::strip)
                            .filter(v -> !v.isEmpty())
                            .toList();
        }
    }
}
