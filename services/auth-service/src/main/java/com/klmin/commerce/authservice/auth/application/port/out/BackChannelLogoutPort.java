package com.klmin.commerce.authservice.auth.application.port.out;

import java.util.List;
import java.util.UUID;

/**
 * 로그인을 끝냈다고 클라이언트(Gateway)에 알린다 (OIDC Back-Channel Logout, ADR 0034). 클라이언트는 그 SSO 세션으로 로그인한
 * 자기 세션을 바로 끝낸다. 보내기만 하고 다시 보내는 일은 {@code BackChannelLogoutService} 가 한다 (ADR 0035)
 */
public interface BackChannelLogoutPort {

    /** 알릴 주소({@code backchannel-logout-uri})가 있는 클라이언트 id */
    List<String> clients();

    /**
     * 한 클라이언트에 logout token 을 한 번 보낸다. 실패해도 예외를 던지지 않는다
     *
     * @param userId 로그아웃한 사용자 ({@code sub})
     * @param sid    끝난 SSO 세션 식별자 ({@code sid}). null 이면 그 사용자의 모든 로그인
     * @return 클라이언트가 2xx 로 받았으면 true
     */
    boolean send(String clientId, UUID userId, String sid);
}
