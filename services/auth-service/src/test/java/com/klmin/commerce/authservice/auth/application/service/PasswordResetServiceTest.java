package com.klmin.commerce.authservice.auth.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.EmailVerificationDisabledException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.ResetPasswordCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 비밀번호 찾기 (ADR 0044 6절) */
class PasswordResetServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private static final UserId USER = UserId.of(UUID.fromString("01900000-0000-7000-8001-000000000007"));
    private static final String EMAIL = "me@example.com";
    private static final String CLIENT = "203.0.113.1";

    private final InMemoryAuthPorts.MutableClock clock = new InMemoryAuthPorts.MutableClock(NOW);
    private final InMemoryAuthPorts.Users users = new InMemoryAuthPorts.Users();
    private final InMemoryAuthPorts.LoginAttempts attempts = new InMemoryAuthPorts.LoginAttempts(clock);
    private final InMemoryAuthPorts.Mailbox mailbox = new InMemoryAuthPorts.Mailbox();
    /** 모든 기기를 끝낸 회원과, 그때 저장돼 있던 비밀번호 해시 */
    private final List<String> endedDevices = new ArrayList<>();

    private final EmailVerificationService emailVerification = emailVerification(true);
    private final PasswordResetService service = service(emailVerification);

    private EmailVerificationService emailVerification(boolean enabled) {
        return new EmailVerificationService(
                new InMemoryAuthPorts.EmailCodes(clock),
                new InMemoryAuthPorts.RateLimits(clock),
                mailbox,
                EmailVerificationServiceTest.policy(enabled),
                clock);
    }

    private PasswordResetService service(EmailVerificationService emailVerification) {
        DeviceService devices = new DeviceService(null, null, null, null, clock) {
            @Override
            int logoutAll(UUID userId) {
                endedDevices.add(userId + " "
                        + users.findById(UserId.of(userId)).orElseThrow().passwordHash());
                return 1;
            }
        };
        return new PasswordResetService(
                users,
                new InMemoryAuthPorts.Hasher(),
                attempts,
                emailVerification,
                devices,
                new AccountService(users, new InMemoryAuthPorts.SocialIdentities(), emailVerification, clock));
    }

    @BeforeEach
    void setUp() {
        users.save(User.register(USER, "alice", "hashed:old-password", new Nickname("느긋한고래4821"), NOW)
                .withEmail(new VerifiedEmail(new EmailAddress(EMAIL), NOW)));
    }

    private void sendCode(String email) {
        service.sendResetCode(new SendEmailCodeCommand(email, CLIENT));
    }

    private void reset(String email, String code, String password) {
        service.reset(new ResetPasswordCommand(email, code, password, CLIENT));
    }

    private String passwordHash() {
        return users.findById(USER).orElseThrow().passwordHash();
    }

    @Test
    void 코드로_비밀번호를_바꾼_뒤_모든_기기를_끝내고_코드는_한_번만_쓴다() {
        sendCode("ME@example.com ");
        String code = mailbox.lastCode();
        assertThat(mailbox.sent.getLast().text()).contains(code, "아이디: alice");
        clock.advance(Duration.ofMinutes(1));

        reset(EMAIL, code, "new-password");

        assertThat(passwordHash()).isEqualTo("hashed:new-password");
        assertThat(users.findById(USER).orElseThrow().updatedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(endedDevices).containsExactly(USER.value() + " hashed:new-password");
        assertThatThrownBy(() -> reset(EMAIL, code, "other-password")).isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 규칙에_안_맞는_비밀번호는_코드를_쓰지_않고_거절한다() {
        sendCode(EMAIL);
        String code = mailbox.lastCode();
        assertThatThrownBy(() -> reset(EMAIL, code, "short"))
                .isInstanceOf(DomainValidationException.class)
                .isNotInstanceOf(InvalidEmailCodeException.class);
        reset(EMAIL, code, "new-password");
    }

    @Test
    void 틀린_코드와_가입용_코드로는_바꾸지_못한다() {
        sendCode(EMAIL);
        String code = mailbox.lastCode();
        assertThatThrownBy(() -> reset(EMAIL, code.equals("000000") ? "111111" : "000000", "new-password"))
                .isInstanceOf(InvalidEmailCodeException.class);

        do {
            clock.advance(Duration.ofMinutes(20));
            emailVerification.sendSignUpCode(new SendEmailCodeCommand(EMAIL, CLIENT));
        } while (mailbox.lastCode().equals(code));
        assertThatThrownBy(() -> reset(EMAIL, mailbox.lastCode(), "new-password"))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThat(passwordHash()).isEqualTo("hashed:old-password");
        assertThat(endedDevices).isEmpty();
    }

    @Test
    void 가입되지_않은_이메일에는_코드_없이_안내만_보낸다() {
        sendCode("nobody@example.com");

        assertThat(mailbox.sent).singleElement().satisfies(mail -> {
            assertThat(mail.to()).isEqualTo("nobody@example.com");
            assertThat(mail.subject() + mail.text()).contains("계정이 없습니다").doesNotContainPattern("[0-9]");
        });
        assertThatThrownBy(() -> reset("nobody@example.com", "123456", "new-password"))
                .isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 소셜로만_가입한_회원에게는_코드_없이_소셜_로그인을_안내한다() {
        String email = "social@example.com";
        users.save(User.registerSocial(
                UserId.of(UUID.randomUUID()),
                new Nickname("푸른고래"),
                new VerifiedEmail(new EmailAddress(email), NOW),
                NOW));
        sendCode(email);

        assertThat(mailbox.sent)
                .singleElement()
                .satisfies(mail -> assertThat(mail.subject() + mail.text())
                        .contains("소셜 로그인으로 가입한 계정")
                        .doesNotContainPattern("[0-9]"));
        assertThatThrownBy(() -> reset(email, "123456", "new-password")).isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 옛_비밀번호를_틀려_잠겼어도_바꾸면_로그인할_수_있다() {
        String client = AuthService.clientKey("alice", CLIENT);
        String account = AuthService.accountKey("alice");
        attempts.recordFailure(client, Duration.ofMinutes(15));
        attempts.recordFailure(account, Duration.ofMinutes(15));
        sendCode(EMAIL);
        reset(EMAIL, mailbox.lastCode(), "new-password");

        assertThat(attempts.lockedFor(client, 1)).isEmpty();
        assertThat(attempts.lockedFor(account, 1)).isEmpty();
    }

    @Test
    void 끈_환경에서는_보내지_않는다() {
        assertThatThrownBy(
                        () -> service(emailVerification(false)).sendResetCode(new SendEmailCodeCommand(EMAIL, CLIENT)))
                .isInstanceOf(EmailVerificationDisabledException.class);
    }

    @Test
    void 명령의_toString_에_비밀번호와_코드가_없다() {
        assertThat(new ResetPasswordCommand(EMAIL, "123456", "new-password", CLIENT).toString())
                .doesNotContain(EMAIL, "123456", "new-password");
    }
}
