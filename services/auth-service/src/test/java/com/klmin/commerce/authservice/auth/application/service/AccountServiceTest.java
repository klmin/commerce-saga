package com.klmin.commerce.authservice.auth.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.AccountNotFoundException;
import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.EmailAlreadyRegisteredException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.LastLoginMethodException;
import com.klmin.commerce.authservice.auth.application.SocialProviderAlreadyLinkedException;
import com.klmin.commerce.authservice.auth.application.port.in.AccountResult;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.UserStatus;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 내 계정 (ADR 0044 5절) */
class AccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private static final String EMAIL = "me@example.com";
    private static final SocialIdentity GOOGLE = new SocialIdentity(SocialProvider.GOOGLE, "g-1");
    private static final SocialIdentity KAKAO = new SocialIdentity(SocialProvider.KAKAO, "k-1");

    private final InMemoryAuthPorts.MutableClock clock = new InMemoryAuthPorts.MutableClock(NOW);
    private final InMemoryAuthPorts.Users users = new InMemoryAuthPorts.Users();
    private final InMemoryAuthPorts.SocialIdentities identities = new InMemoryAuthPorts.SocialIdentities();
    private final InMemoryAuthPorts.Mailbox mailbox = new InMemoryAuthPorts.Mailbox();
    private final EmailVerificationService emailVerification = new EmailVerificationService(
            new InMemoryAuthPorts.EmailCodes(clock),
            new InMemoryAuthPorts.RateLimits(clock),
            mailbox,
            EmailVerificationServiceTest.policy(true),
            clock);
    private final AccountService service = new AccountService(users, identities, emailVerification, clock);

    /** 이메일을 받기 전에 가입한 회원 */
    private final UUID alice = users.save(
                    User.register(UserId.of(UUID.randomUUID()), "alice", "hash", new Nickname("느긋한 고래 4821"), NOW))
            .id()
            .value();
    /** 소셜로만 가입한 회원 */
    private final UUID social = users.save(User.registerSocial(
                    UserId.of(UUID.randomUUID()),
                    new Nickname("푸른 고래"),
                    new VerifiedEmail(new EmailAddress("social@example.com"), NOW),
                    NOW))
            .id()
            .value();

    @Test
    void 닉네임을_다듬어_바꾸고_나머지는_그대로다() {
        clock.advance(Duration.ofMinutes(1));

        assertThat(service.changeNickname(alice, " 푸른고래 ")).isEqualTo("푸른고래");

        assertThat(service.account(alice)).isEqualTo(new AccountResult("푸른고래", "alice", null, Map.of()));
        User user = users.findById(UserId.of(alice)).orElseThrow();
        assertThat(user.passwordHash()).isEqualTo("hash");
        assertThat(user.updatedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThatThrownBy(() -> service.changeNickname(alice, "운영자")).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 코드로_이메일을_한_번만_등록한다() {
        service.sendEmailCode(alice, new SendEmailCodeCommand("ME@example.com", "203.0.113.1"));
        String code = mailbox.lastCode();
        assertThatThrownBy(() -> service.registerEmail(alice, EMAIL, code.equals("000000") ? "111111" : "000000"))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThat(service.account(alice).email()).isNull();

        service.registerEmail(alice, EMAIL, code);

        assertThat(service.account(alice).email()).isEqualTo(EMAIL);
        assertThatThrownBy(() -> service.sendEmailCode(alice, new SendEmailCodeCommand("b@example.com", "203.0.113.1")))
                .isInstanceOf(EmailAlreadyRegisteredException.class);
        assertThatThrownBy(() -> service.registerEmail(alice, "b@example.com", "123456"))
                .isInstanceOf(EmailAlreadyRegisteredException.class);
    }

    @Test
    void 다른_회원의_이메일인지는_코드를_맞힌_뒤에만_알린다() {
        service.sendEmailCode(alice, new SendEmailCodeCommand("social@example.com", "203.0.113.1"));
        String code = mailbox.lastCode();

        assertThatThrownBy(() ->
                        service.registerEmail(alice, "social@example.com", code.equals("000000") ? "111111" : "000000"))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThatThrownBy(() -> service.registerEmail(alice, "social@example.com", code))
                .isInstanceOf(DuplicateEmailException.class);
        assertThat(service.account(alice).email()).isNull();
    }

    @Test
    void 소셜_계정을_연결한다_같은_것을_다시_연결해도_그대로다() {
        service.linkSocial(alice, GOOGLE);
        service.linkSocial(alice, GOOGLE);
        service.linkSocial(alice, KAKAO);

        assertThat(service.account(alice).identities()).containsOnlyKeys(SocialProvider.GOOGLE, SocialProvider.KAKAO);
        assertThatThrownBy(() -> service.linkSocial(alice, new SocialIdentity(SocialProvider.GOOGLE, "g-2")))
                .isInstanceOf(SocialProviderAlreadyLinkedException.class);
    }

    @Test
    void 다른_회원에_붙은_소셜_계정은_옮기지_않는다() {
        service.linkSocial(social, GOOGLE);

        assertThatThrownBy(() -> service.linkSocial(alice, GOOGLE))
                .isInstanceOf(DuplicateSocialIdentityException.class);

        assertThat(identities.findUser(GOOGLE)).contains(UserId.of(social));
    }

    @Test
    void 해제는_로그인_수단이_하나_이상_남을_때만_된다() {
        service.linkSocial(social, GOOGLE);
        assertThatThrownBy(() -> service.unlinkSocial(social, SocialProvider.GOOGLE))
                .isInstanceOf(LastLoginMethodException.class);
        service.unlinkSocial(social, SocialProvider.KAKAO); // 붙어 있지 않으면 아무 일도 없다
        service.linkSocial(social, KAKAO);
        service.unlinkSocial(social, SocialProvider.GOOGLE);
        assertThat(service.account(social).identities()).containsOnlyKeys(SocialProvider.KAKAO);

        // 비밀번호가 있으면 소셜은 모두 뗄 수 있다
        service.linkSocial(alice, GOOGLE);
        service.unlinkSocial(alice, SocialProvider.GOOGLE);
        assertThat(service.account(alice).identities()).isEmpty();
    }

    @Test
    void 같은_회사_계정이_둘이어도_하나의_로그인_수단으로_세고_함께_해제한다() {
        // 가입 마무리의 이메일 연결로는 같은 회사의 계정이 둘 붙을 수 있다
        identities.link(GOOGLE, UserId.of(social), NOW);
        identities.link(new SocialIdentity(SocialProvider.GOOGLE, "g-2"), UserId.of(social), NOW);
        assertThatThrownBy(() -> service.unlinkSocial(social, SocialProvider.GOOGLE))
                .isInstanceOf(LastLoginMethodException.class);

        service.linkSocial(social, KAKAO);
        service.unlinkSocial(social, SocialProvider.GOOGLE);
        assertThat(identities.linked).containsOnlyKeys(KAKAO);
    }

    @Test
    void 정지됐거나_없는_회원은_아무것도_할_수_없다() {
        User user = users.findById(UserId.of(alice)).orElseThrow();
        users.save(new User(
                user.id(),
                user.loginId(),
                user.passwordHash(),
                user.nickname(),
                user.email(),
                user.roles(),
                UserStatus.SUSPENDED,
                NOW,
                NOW));

        assertThatThrownBy(() -> service.account(alice)).isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> service.changeNickname(alice, "푸른고래")).isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> service.linkSocial(alice, GOOGLE)).isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> service.account(UUID.randomUUID())).isInstanceOf(AccountNotFoundException.class);
    }
}
