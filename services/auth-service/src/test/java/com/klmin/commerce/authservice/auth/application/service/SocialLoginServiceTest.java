package com.klmin.commerce.authservice.auth.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SocialSignUpCommand;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.UserStatus;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SocialLoginServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private static final SocialIdentity GOOGLE = new SocialIdentity(SocialProvider.GOOGLE, "g-1");
    private static final VerifiedEmail EMAIL = new VerifiedEmail(new EmailAddress("me@example.com"), NOW);

    private final InMemoryAuthPorts.MutableClock clock = new InMemoryAuthPorts.MutableClock(NOW);
    private final InMemoryAuthPorts.Users users = new InMemoryAuthPorts.Users();
    private final InMemoryAuthPorts.SocialIdentities identities = new InMemoryAuthPorts.SocialIdentities();
    private final InMemoryAuthPorts.UserEvents events = new InMemoryAuthPorts.UserEvents();
    private final InMemoryAuthPorts.Mailbox mailbox = new InMemoryAuthPorts.Mailbox();
    private final EmailVerificationService emailVerification = new EmailVerificationService(
            new InMemoryAuthPorts.EmailCodes(clock),
            new InMemoryAuthPorts.RateLimits(clock),
            mailbox,
            EmailVerificationServiceTest.policy(true),
            clock);
    private final SocialLoginService service =
            new SocialLoginService(users, identities, events, emailVerification, clock);

    private User member() {
        return users.save(User.register(UserId.of(UUID.randomUUID()), "alice", "hash", new Nickname("느긋한 고래 4821"), NOW)
                .withEmail(EMAIL));
    }

    @Test
    void 처음_온_소셜_계정으로_가입하면_다음부터_그_회원으로_로그인된다() {
        assertThat(service.findMember(GOOGLE)).isEmpty();

        AuthenticatedUserResult joined = service.signUp(new SocialSignUpCommand(GOOGLE, EMAIL, " 푸른고래 "));

        assertThat(joined.loginId()).isNull();
        assertThat(joined.nickname()).isEqualTo("푸른고래");
        assertThat(joined.roles()).containsExactly("USER");
        assertThat(joined.userId().version()).isEqualTo(7);
        assertThat(service.findMember(GOOGLE)).contains(joined);
        assertThat(service.findMember(new SocialIdentity(SocialProvider.GOOGLE, "g-2")))
                .isEmpty();
        assertThat(events.log).containsExactly("UserRegistered:" + joined.userId() + "@" + NOW);
    }

    @Test
    void 이메일이_기존_회원의_것이면_가입은_거절하고_연결만_된다() {
        User member = member();
        assertThatThrownBy(() -> service.signUp(new SocialSignUpCommand(GOOGLE, EMAIL, "푸른고래")))
                .isInstanceOf(DuplicateEmailException.class);
        assertThat(identities.linked).isEmpty();

        assertThat(service.link(GOOGLE, EMAIL).userId()).isEqualTo(member.id().value());

        assertThat(service.findMember(GOOGLE).orElseThrow().loginId()).isEqualTo("alice");
        assertThat(users.byId).hasSize(1);
        assertThat(events.log).isEmpty();
        assertThatThrownBy(() -> service.link(GOOGLE, EMAIL)).isInstanceOf(DuplicateSocialIdentityException.class);
    }

    @Test
    void 정지된_회원에는_연결도_로그인도_되지_않는다() {
        User m = member();
        service.link(GOOGLE, EMAIL);
        users.save(new User(
                m.id(),
                m.loginId(),
                m.passwordHash(),
                m.nickname(),
                m.email(),
                m.roles(),
                UserStatus.SUSPENDED,
                NOW,
                NOW));

        assertThatThrownBy(() -> service.findMember(GOOGLE)).isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.link(new SocialIdentity(SocialProvider.GOOGLE, "g-2"), EMAIL))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(identities.linked).hasSize(1);
    }

    @Test
    void 없는_회원에는_연결할_수_없고_쓸_수_없는_닉네임이면_가입되지_않는다() {
        assertThatThrownBy(() -> service.link(GOOGLE, EMAIL)).isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.signUp(new SocialSignUpCommand(GOOGLE, EMAIL, "관리자")))
                .isInstanceOf(DomainValidationException.class);
        assertThat(users.byId).isEmpty();
    }

    @Test
    void 소셜용_코드만_통한다() {
        SendEmailCodeCommand command = new SendEmailCodeCommand("Me@Example.com", "203.0.113.1");
        service.sendCode(command);
        String code = mailbox.lastCode();
        assertThat(mailbox.sent.getLast().text()).contains(code, "다른 사람에게 알려 주지 마세요");

        assertThatThrownBy(() -> emailVerification.verify(EmailCodePurpose.SIGNUP, "me@example.com", code))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThat(service.verifyEmail("me@example.com", code)).isEqualTo(EMAIL);
        assertThatThrownBy(() -> service.verifyEmail("me@example.com", code))
                .isInstanceOf(InvalidEmailCodeException.class);
    }
}
