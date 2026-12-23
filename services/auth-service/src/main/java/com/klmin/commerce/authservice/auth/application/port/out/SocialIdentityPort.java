package com.klmin.commerce.authservice.auth.application.port.out;

import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.UserId;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/** 회원의 소셜 로그인 수단 */
public interface SocialIdentityPort {

    Optional<UserId> findUser(SocialIdentity identity);

    /** 이미 어느 회원에든 붙어 있으면 {@link com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException} */
    void link(SocialIdentity identity, UserId userId, Instant linkedAt);

    /** 회원에 붙은 회사와 처음 붙인 때. 붙인 순서 */
    Map<SocialProvider, Instant> findProviders(UserId userId);

    /** 그 회사의 소셜 계정을 모두 뗀다. 없으면 아무 일도 없다 */
    void unlink(UserId userId, SocialProvider provider);
}
