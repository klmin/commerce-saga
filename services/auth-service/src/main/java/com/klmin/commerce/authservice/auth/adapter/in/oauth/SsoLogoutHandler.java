package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.adapter.in.web.DeviceSession;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAuthorizationsUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.ManageDevicesUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;

/**
 * OIDC 로그아웃({@code /connect/logout}) 때 끝낼 로그인을 정한다 (ADR 0017 "SSO 로그아웃", ADR 0071).
 * <ul>
 *   <li>{@code id_token_hint} 의 로그인({@code sid}): SSO 세션이 이미 끝났어도 그 로그인의 인가 기록을 지우고 모든 서비스에 알린다</li>
 *   <li>지금 브라우저의 로그인: 같은 회원이면 함께 끝낸다. 다른 회원이면 그대로 둔다</li>
 * </ul>
 * 인가 기록까지 지워야 이 브라우저의 다른 화면(클라이언트)이 들고 있던 refresh token 으로도 더 갱신하지 못한다.
 * 다른 기기는 그대로 둔다(다른 기기 로그아웃은 기기 화면에서).
 * 기기 id 가 없는 세션(기기를 남기기 전에 로그인한 세션)이면 예전처럼 그 사용자의 인가 기록을 모두 지운다
 */
@Component
class SsoLogoutHandler implements LogoutHandler {

    private final ManageAuthorizationsUseCase authorizations;
    private final ManageDevicesUseCase devices;
    private final LogoutHandler sessionLogout = new SecurityContextLogoutHandler();

    SsoLogoutHandler(ManageAuthorizationsUseCase authorizations, ManageDevicesUseCase devices) {
        this.authorizations = authorizations;
        this.devices = devices;
    }

    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        OidcLogoutAuthenticationToken logout = (OidcLogoutAuthenticationToken) authentication;
        OidcIdToken idToken = logout.getIdToken();
        UUID userId = UserPrincipal.userId(idToken.getSubject()).orElseThrow();
        String sid = idToken.getClaimAsString("sid");
        if (!isCurrentUser(logout, idToken)) {
            endLogin(userId, sid);
            return;
        }
        String deviceId = DeviceSession.currentDeviceId(request);
        if (deviceId == null) {
            authorizations.revokeAll(userId);
        } else {
            boolean sameLogin =
                    devices.sid(userId, deviceId).filter(s -> s.equals(sid)).isPresent();
            if (!sameLogin) {
                endLogin(userId, sid);
            }
            devices.loggedOut(userId, deviceId);
        }
        sessionLogout.logout(request, response, (Authentication) logout.getPrincipal());
    }

    private void endLogin(UUID userId, String sid) {
        if (sid != null) {
            devices.endLogin(userId, sid);
        }
    }

    private static boolean isCurrentUser(OidcLogoutAuthenticationToken logout, OidcIdToken idToken) {
        return logout.isPrincipalAuthenticated()
                && ((Authentication) logout.getPrincipal()).getName().equals(idToken.getSubject());
    }
}
