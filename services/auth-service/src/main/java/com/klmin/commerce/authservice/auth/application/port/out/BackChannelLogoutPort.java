package com.klmin.commerce.authservice.auth.application.port.out;

import java.util.UUID;

/**
 * 로그인을 끝냈다고 클라이언트(Gateway)에 알린다 (OIDC Back-Channel Logout, ADR 0034). 클라이언트는 그 SSO 세션으로 로그인한
 * 자기 세션을 바로 끝낸다. 실패해도 예외를 던지지 않는다: 로그아웃은 이미 끝났고, 알림이 못 가면 클라이언트 세션은
 * access token 이 끝날 때(최대 15분) 갱신이 거절되어 끝난다
 */
public interface BackChannelLogoutPort {

    /**
     * @param userId 로그아웃한 사용자 ({@code sub})
     * @param sid    끝난 SSO 세션 식별자 ({@code sid}). null 이면 그 사용자의 모든 로그인
     */
    void loggedOut(UUID userId, String sid);
}
