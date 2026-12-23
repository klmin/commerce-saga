package com.klmin.commerce.authservice.auth.application.port.out;

import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.UserId;

import java.time.Instant;
import java.util.Optional;

/** 회원의 소셜 로그인 수단 */
public interface SocialIdentityPort {

    Optional<UserId> findUser(SocialIdentity identity);

    /** 이미 어느 회원에든 붙어 있으면 {@link com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException} */
    void link(SocialIdentity identity, UserId userId, Instant linkedAt);
}
