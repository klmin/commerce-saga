package com.klmin.commerce.authservice.auth.application.port.in;

import java.time.Instant;
import java.util.Optional;

/**
 * refresh token 회전과 재사용 감지 (ADR 0031). 갱신마다 refresh token 이 새것으로 바뀌고, 바뀌기 전 토큰은 그 만료까지 기억한다.
 * 기억한 옛 토큰이 다시 오면 탈취된 토큰을 누군가 쓴 것으로 보고 그 인가 기록(그 로그인의 토큰 전부)을 끊는다
 */
public interface RefreshTokenReuseUseCase {

    /** 인가 기록의 refresh token 이 바뀌었다. 옛 토큰을 그 만료 시각까지 기억한다(원문이 아니라 해시) */
    void rotated(String authorizationId, String previousToken, Instant previousExpiresAt);

    /**
     * 회전으로 이미 바뀐 옛 refresh token 이면 그 인가 기록 id. 찾으면 재사용으로 기록(로그·메트릭)한다
     */
    Optional<String> detectReuse(String token);
}
