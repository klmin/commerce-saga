package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageDevicesUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.TokenClaimsUseCase;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

/**
 * SAS 가 만드는 access token·ID token 에 {@code roles} 를 넣는다 (ADR 0017, 클레임은 ADR 0008 과 같다).
 * {@code roles} 는 쇼핑몰 권한이라 쇼핑몰 클라이언트({@code auth.oauth.roles-clients})의 토큰에만 넣는다 (ADR 0070).
 * {@code sub} 는 principal 이름(= userId 의 UUID 문자열, {@link PasswordAuthenticationProvider}) 그대로다.
 * <p>
 * 역할은 로그인 때 값이 아니라 <b>토큰을 만들 때마다 DB 에서</b> 읽는다. refresh 로 새 토큰을 받을 때 역할 변경이 반영되고,
 * 정지·삭제된 사용자는 {@code invalid_grant} 로 갱신이 거절된다.
 * <p>
 * ID token 에는 화면에 보일 닉네임을 {@code nickname}, 로그인 아이디를 {@code preferred_username} 으로 넣는다. access token 에는 넣지 않는다:
 * 서비스는 사용자를 {@code sub} 로만 안다.
 * <p>
 * {@code sid} 는 인가 기록의 기기({@code device_id})로 찾은 SSO 세션 id 의 해시로 늘 넣는다.
 * <ul>
 *   <li>ID token (ADR 0034): SAS 도 같은 식으로 넣지만 세션 목록을 Pod 메모리에서 찾아 다른 Pod·재시작 뒤면 빠진다. Gateway 는 이 값으로
 *       로그인 세션을 기억해 Back-Channel Logout 을 받는다. 기기 기록이 없으면(예전 세션) SAS 값 그대로</li>
 *   <li>access token (ADR 0038): 같은 값. Gateway 가 로그아웃한 로그인의 Bearer 토큰을 이 값으로 거절한다. 기기 기록이 없으면 넣지 않는다
 *       (그 토큰은 {@code sub} 기준으로만 끊긴다)</li>
 * </ul>
 */
@Component
class UserClaimsTokenCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final TokenClaimsUseCase useCase;
    private final ManageDevicesUseCase devices;
    private final Set<String> rolesClients;

    UserClaimsTokenCustomizer(
            TokenClaimsUseCase useCase,
            ManageDevicesUseCase devices,
            @Value("${auth.oauth.roles-clients}") Set<String> rolesClients) {
        this.useCase = useCase;
        this.devices = devices;
        this.rolesClients = rolesClients;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        boolean accessToken = OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType());
        boolean idToken =
                OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue());
        if (!accessToken && !idToken) {
            return;
        }
        // 우리 로그인 폼을 거치지 않은 principal 이면 거절. client_credentials 같은 grant 는 등록하지 않는다
        UUID userId = UserPrincipal.userId(context.getPrincipal().getName())
                .orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT)));
        AuthenticatedUserResult user;
        try {
            user = useCase.currentClaims(userId);
        } catch (InvalidCredentialsException e) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT, "사용할 수 없는 계정", null));
        }
        if (rolesClients.contains(context.getRegisteredClient().getClientId())) {
            // 변경 가능한 ArrayList 로: SAS 는 토큰 클레임을 인가 기록(JSON)에 저장하고 다시 읽는데, 역직렬화 허용 목록에
            // List.of 계열(ImmutableCollections)은 없다
            context.getClaims()
                    .claim(
                            "roles",
                            new ArrayList<>(user.roles().stream().sorted().toList()));
        }
        if (idToken) {
            if (user.loginId() != null) {
                context.getClaims().claim(StandardClaimNames.PREFERRED_USERNAME, user.loginId());
            }
            context.getClaims().claim(StandardClaimNames.NICKNAME, user.nickname());
        }
        if (context.getAuthorization() != null) {
            String deviceId = context.getAuthorization().getAttribute(DeviceTaggingAuthorizationService.ATTRIBUTE);
            if (deviceId != null) {
                devices.sid(userId, deviceId)
                        .ifPresent(sid -> context.getClaims().claim("sid", sid));
            }
        }
    }
}
