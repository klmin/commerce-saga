package com.klmin.commerce.authservice.auth.application.port.in;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 로그인 기기 관리 (후속 5-6, ADR 0017). 기기 하나 = 브라우저 하나의 SSO 로그인 세션({@code AUTH_SESSION}).
 * 그 세션에서 로그인한 화면들(클라이언트)의 인가 기록(refresh token)을 기기에 묶는다.
 * 기기는 SSO 세션이 살아 있거나 그 기기의 refresh token 이 살아 있는 동안 보인다(화면은 SSO 세션이 끝나도 refresh 로 로그인을 이어간다)
 */
public interface ManageDevicesUseCase {

    /** 로그인(또는 가입 후 로그인)한 SSO 세션을 기기로 남긴다 @return 새 기기 id (세션에 둔다) */
    String register(UUID userId, String sessionId, String userAgent);

    /** 이 사용자의 기기. 지금 기기가 맨 앞, 그다음 최근 활동 순 */
    List<DeviceResult> devices(UUID userId, String currentDeviceId);

    /** 다른 기기 하나를 로그아웃: SSO 세션과 그 기기의 인가 기록을 지운다. 지금 기기는 로그아웃(OIDC)으로 */
    void logout(UUID userId, String deviceId, String currentDeviceId);

    /** 지금 기기를 뺀 모든 기기를 로그아웃 @return 로그아웃한 기기 수 */
    int logoutOthers(UUID userId, String currentDeviceId);

    /** 이 기기가 OIDC 로그아웃했다(SSO 세션은 SAS 가 끝낸다): 이 기기의 인가 기록을 지우고 기기를 잊는다 */
    void loggedOut(UUID userId, String deviceId);

    /**
     * 지금 브라우저의 SSO 세션이 아닌 로그인을 OIDC {@code sid} 로 끝낸다 (ADR 0071). 기기 기록이 이미 없어도 서비스에는 알린다:
     * 서비스의 세션이 우리 기록보다 오래 남을 수 있다
     */
    void endLogin(UUID userId, String sid);

    /**
     * 이 기기의 OIDC {@code sid}(SSO 세션 id 해시, ADR 0034). ID token 에 넣어 Gateway 가 로그인 세션을 기억하고,
     * 로그아웃 때 같은 값으로 알린다 @return 기기 기록이 없으면 비어 있음
     */
    Optional<String> sid(UUID userId, String deviceId);

    /** 이 사용자의 새 인가 기록(SSO 로 다른 화면 로그인 등 = 새 refresh token)이 기기에 묶였다: 기기 기록의 보존 기간을 늘린다 */
    void authorized(UUID userId);
}
