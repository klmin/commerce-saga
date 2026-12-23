package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import jakarta.servlet.http.HttpSession;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 회원이 아직 없는 소셜 로그인 결과. 가입을 마칠 때까지 SSO 세션에 두고, 단계마다 {@link #TTL} 만큼 남긴다.
 * 세션(Redis)에 직렬화되므로 도메인 타입 대신 기본 타입만 가진다
 *
 * @param email      회사가 알려 준 이메일(없으면 null). 코드를 보낸 뒤에는 그 이메일
 * @param verifiedAt 우리 코드로 인증한 때. 아직이면 null
 * @param nickname   화면에 채워 둘 무작위 이름
 */
record PendingSocialLogin(String provider, String subject, String email, Instant verifiedAt, String nickname,
                          Instant expiresAt) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
    private static final String ATTRIBUTE = "commerce.pendingSocialLogin";
    private static final Duration TTL = Duration.ofMinutes(10);

    static PendingSocialLogin start(SocialIdentity identity, String email, Instant now) {
        return new PendingSocialLogin(identity.provider().id(), identity.subject(), email, null,
                Nickname.random(ThreadLocalRandom.current()).value(), now.plus(TTL));
    }

    static Optional<PendingSocialLogin> find(HttpSession session, Instant now) {
        return session != null && session.getAttribute(ATTRIBUTE) instanceof PendingSocialLogin pending
                && now.isBefore(pending.expiresAt()) ? Optional.of(pending) : Optional.empty();
    }

    void save(HttpSession session) {
        session.setAttribute(ATTRIBUTE, this);
    }

    static void clear(HttpSession session) {
        session.removeAttribute(ATTRIBUTE);
    }

    /** 이 이메일로 코드를 보냈다. 메일을 확인하는 동안 끝나지 않게 늘리고, 앞서 인증한 이메일이 있으면 버린다 */
    PendingSocialLogin codeSent(EmailAddress to, Instant now) {
        return new PendingSocialLogin(provider, subject, to.value(), null, nickname, now.plus(TTL));
    }

    PendingSocialLogin verified(VerifiedEmail verified) {
        return new PendingSocialLogin(provider, subject, verified.address().value(), verified.verifiedAt(), nickname,
                verified.verifiedAt().plus(TTL));
    }

    SocialIdentity identity() {
        return new SocialIdentity(SocialProvider.of(provider), subject);
    }

    Optional<VerifiedEmail> verifiedEmail() {
        return verifiedAt == null ? Optional.empty() : Optional.of(new VerifiedEmail(new EmailAddress(email), verifiedAt));
    }

    @Override
    public String toString() {
        return "PendingSocialLogin[provider=" + provider + ", verified=" + (verifiedAt != null) + "]";
    }
}
