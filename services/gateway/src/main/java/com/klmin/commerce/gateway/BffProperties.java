package com.klmin.commerce.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Locale;

/**
 * Gateway 를 BFF(OAuth2 클라이언트)로 쓸 때의 설정 (ADR 0017, 설계 문서 6·7절). application.yml 의 {@code gateway.bff}.
 *
 * @param issuer             SAS 공개 주소({@code AUTH_ISSUER}). 브라우저가 가는 인가·로그아웃 주소와 ID 토큰 {@code iss} 검사
 * @param internalUrl        SAS 내부 주소({@code AUTH_INTERNAL_URL}). 토큰 교환·JWKS (컨테이너 안에서 공개 주소가 자기 자신을 가리키지 않게)
 * @param adminClientHost    이 호스트(포트 포함, 예 {@code admin.example.com}, {@code localhost:5174})로 들어온 로그인은
 *                           {@code gateway-admin} 클라이언트. 비우면(경로 방식) 늘 {@code gateway-web}
 * @param webHome            로그인·로그아웃 뒤 기본으로 갈 사용자 화면. 절대 주소 또는 경로({@code /})
 * @param adminHome          관리자 화면. 절대 주소 또는 경로({@code /admin/})
 * @param web                {@code gateway-web} 클라이언트
 * @param admin              {@code gateway-admin} 클라이언트
 * @param accountPage        사용자 화면에 "내 계정" 링크를 보인다. 앞단이 {@code /account/*} 를 auth-service 로 보내지 않는 환경은 끈다
 * @param clientKey          SAS 토큰 요청에 붙이는 클라이언트 인증(private_key_jwt) 서명 키 (ADR 0033)
 */
@ConfigurationProperties("gateway.bff")
record BffProperties(String issuer, String internalUrl, String adminClientHost, String webHome, String adminHome,
                     Client web, Client admin, boolean accountPage, ClientKey clientKey) {

    static final String WEB = "gateway-web";
    static final String ADMIN = "gateway-admin";

    BffProperties {
        if (issuer == null || issuer.isBlank() || issuer.endsWith("/")) {
            throw new IllegalStateException("gateway.bff.issuer(AUTH_ISSUER) 가 필요하고 / 로 끝나면 안 된다: " + issuer);
        }
        clientKey = clientKey == null ? new ClientKey(null, null, null, null) : clientKey;
        adminClientHost = adminClientHost == null ? "" : adminClientHost.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * @param redirectUri 인가 코드 콜백. auth-service 에 등록된 값과 정확히 같아야 한다
     */
    record Client(String redirectUri) {
    }

    /**
     * Gateway 의 클라이언트 인증 키 (ADR 0033). 고르는 순서는 auth-service 서명 키(ADR 0008)와 같다:
     * 1. 주입받은 키(privateKeyLocation + keyId, k8s Secret)  2. 로컬 개발용 키 파일(있으면 쓰고 없으면 만든다).
     * 둘 다 없으면 기동 실패(Gateway 가 여럿이면 같은 키여야 해서 임시 키는 쓰지 않는다)
     *
     * @param keyId              kid. client_assertion 헤더와 {@code /bff/jwks} 에 들어가 auth-service 가 키를 고른다
     * @param privateKeyLocation RSA PKCS#8 PEM (예: {@code file:/etc/gateway-client-key/private.pem})
     * @param devKeyFile         로컬 개발용 키 파일 경로
     * @param publishedKeys      서명하지 않고 JWKS 에만 함께 내보낼 공개키. 키를 바꿀 때 다음 키를 미리(1단계), 바꾼 뒤에는 이전 키를(2단계)
     *                           넣어 롤링 중 어느 Pod 의 JWKS 를 읽어도 두 키가 다 보이게 한다 (ADR 0033 "키 교체")
     */
    record ClientKey(String keyId, String privateKeyLocation, String devKeyFile, List<PublishedKey> publishedKeys) {

        ClientKey {
            publishedKeys = publishedKeys == null ? List.of() : List.copyOf(publishedKeys);
        }

        /** @param publicKeyLocation RSA 공개키 (X.509 PEM) */
        record PublishedKey(String keyId, String publicKeyLocation) {
        }
    }
}
