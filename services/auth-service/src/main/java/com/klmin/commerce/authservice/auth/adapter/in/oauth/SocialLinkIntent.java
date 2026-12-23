package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import jakarta.servlet.http.HttpSession;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 로그인한 회원이 내 계정 화면에서 "연결"을 눌렀다는 표시. 세션에 두고 소셜 로그인이 끝나면 한 번만 쓴다.
 * 이 표시 없이 돌아온 소셜 로그인은 연결하지 않는다: 회사로 보내는 주소는 GET 이라 다른 사이트가 열게 만들 수 있고,
 * 그 브라우저가 공격자의 소셜 계정으로 로그인돼 있으면 공격자의 로그인 수단이 붙는다. 표시는 CSRF 토큰이 있는 요청만 남긴다
 */
record SocialLinkIntent(UUID userId, String provider, Instant expiresAt) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
    private static final String ATTRIBUTE = "commerce.socialLinkIntent";
    private static final Duration TTL = Duration.ofMinutes(10);

    static void save(HttpSession session, UUID userId, String provider, Instant now) {
        session.setAttribute(ATTRIBUTE, new SocialLinkIntent(userId, provider, now.plus(TTL)));
    }

    /** 꺼내고 지운다. 다른 회사나 다른 회원의 것이거나 오래됐으면 없는 것과 같다 */
    static Optional<SocialLinkIntent> take(HttpSession session, String provider, Optional<UUID> signedIn, Instant now) {
        if (session == null || !(session.getAttribute(ATTRIBUTE) instanceof SocialLinkIntent intent)) {
            return Optional.empty();
        }
        session.removeAttribute(ATTRIBUTE);
        return Optional.of(intent).filter(i -> i.provider().equals(provider) && now.isBefore(i.expiresAt())
                && signedIn.filter(i.userId()::equals).isPresent());
    }
}
