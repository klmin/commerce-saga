package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.EmailCodeThrottledException;
import com.klmin.commerce.authservice.auth.application.EmailVerificationDisabledException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 인증 코드 보내기·확인, 횟수 제한 (ADR 0044 3절) */
class EmailVerificationServiceTest {

    private static final String EMAIL = "me@example.com";
    private static final String CLIENT = "203.0.113.1";

    private final InMemoryAuthPorts.MutableClock clock =
            new InMemoryAuthPorts.MutableClock(Instant.parse("2026-12-23T00:00:00Z"));
    private final InMemoryAuthPorts.Mailbox mailbox = new InMemoryAuthPorts.Mailbox();
    private final EmailVerificationService service = service(true);

    static EmailVerificationPolicy policy(boolean enabled) {
        return new EmailVerificationPolicy(enabled, Duration.ofMinutes(10), 5, Duration.ofSeconds(60),
                Duration.ofHours(1), 5, 20);
    }

    private EmailVerificationService service(boolean enabled) {
        return new EmailVerificationService(new InMemoryAuthPorts.EmailCodes(clock), new InMemoryAuthPorts.RateLimits(clock),
                mailbox, policy(enabled), clock);
    }

    private void send(String email, String clientIp) {
        service.sendSignUpCode(new SendEmailCodeCommand(email, clientIp));
    }

    private void verify(String code) {
        service.verify(EmailCodePurpose.SIGNUP, EMAIL, code);
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Test
    void 코드는_여섯_자리이고_한_번만_쓸_수_있다() {
        send(" ME@example.com", CLIENT);

        assertThat(mailbox.sent.getLast().to()).isEqualTo(EMAIL);
        String code = mailbox.lastCode();
        assertThat(code).matches("[0-9]{6}");
        verify(" " + code + " ");
        assertThatThrownBy(() -> verify(code)).isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 십_분이_지난_코드는_맞지_않는다() {
        send(EMAIL, CLIENT);
        clock.advance(Duration.ofMinutes(10));
        assertThatThrownBy(() -> verify(mailbox.lastCode())).isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 다섯_번_틀리면_맞는_코드도_쓸_수_없다() {
        send(EMAIL, CLIENT);
        String code = mailbox.lastCode();
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> verify(wrong(code))).isInstanceOf(InvalidEmailCodeException.class);
        }
        assertThatThrownBy(() -> verify(code)).isInstanceOf(InvalidEmailCodeException.class);
    }

    @Test
    void 다시_보내면_앞_코드는_무효() {
        send(EMAIL, CLIENT);
        String first = mailbox.lastCode();
        do {
            clock.advance(Duration.ofMinutes(20));
            send(EMAIL, CLIENT);
        } while (mailbox.lastCode().equals(first));

        assertThatThrownBy(() -> verify(first)).isInstanceOf(InvalidEmailCodeException.class);
        verify(mailbox.lastCode());
    }

    @Test
    void 일_분_안에_다시_보내지_못하고_남은_시간을_알린다() {
        send(EMAIL, CLIENT);
        clock.advance(Duration.ofSeconds(20));

        assertThatThrownBy(() -> send(EMAIL, CLIENT)).isInstanceOfSatisfying(EmailCodeThrottledException.class,
                e -> assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(40)));
        assertThat(mailbox.sent).hasSize(1);
    }

    @Test
    void 한_이메일은_한_시간에_다섯_번_한_클라이언트는_스무_번까지() {
        for (int i = 0; i < 5; i++) {
            send(EMAIL, "198.51.100." + i);
            clock.advance(Duration.ofSeconds(60));
        }
        assertThatThrownBy(() -> send(EMAIL, "198.51.100.9")).isInstanceOf(EmailCodeThrottledException.class);

        for (int i = 0; i < 20; i++) {
            send("u" + i + "@example.com", CLIENT);
        }
        assertThatThrownBy(() -> send("u20@example.com", CLIENT)).isInstanceOf(EmailCodeThrottledException.class);
        clock.advance(Duration.ofHours(1));
        send("u20@example.com", CLIENT);
    }

    @Test
    void 메일을_보내지_못하면_기다리지_않고_다시_보낼_수_있다() {
        mailbox.down = true;
        assertThatThrownBy(() -> send(EMAIL, CLIENT)).isInstanceOf(MailNotSentException.class);

        mailbox.down = false;
        send(EMAIL, CLIENT);
        verify(mailbox.lastCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "me", "me@example", "me@exa mple.com", "me@example.com\r\nBcc: x@example.com",
            "a@example.com,b@example.com", "<me@example.com>"})
    void 이메일_형식이_아니면_보내지_않는다(String email) {
        assertThatThrownBy(() -> send(email, CLIENT)).isInstanceOf(DomainValidationException.class);
        assertThat(mailbox.sent).isEmpty();
    }

    @Test
    void 끈_환경에서는_보내지_않는다() {
        assertThatThrownBy(() -> service(false).sendSignUpCode(new SendEmailCodeCommand(EMAIL, CLIENT)))
                .isInstanceOf(EmailVerificationDisabledException.class);
    }
}
