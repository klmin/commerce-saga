package com.klmin.commerce.authservice.auth.application.port.in;

import java.util.Set;
import java.util.UUID;

/**
 * @param loginId 소셜로만 가입한 회원은 null (ADR 0044)
 * @param roles   역할 이름 ({@code USER}, {@code ADMIN})
 */
public record AuthenticatedUserResult(UUID userId, String loginId, String nickname, Set<String> roles) {

    public AuthenticatedUserResult {
        roles = Set.copyOf(roles);
    }
}
