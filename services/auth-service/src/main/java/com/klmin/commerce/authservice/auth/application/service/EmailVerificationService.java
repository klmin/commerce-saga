package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.EmailCodeThrottledException;
import com.klmin.commerce.authservice.auth.application.EmailVerificationDisabledException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.EmailCodePort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import com.klmin.commerce.authservice.auth.application.port.out.RateLimitPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;

/**
 * 이메일 6자리 코드 인증 (ADR 0044 3절). 코드를 받아 넣었다는 것이 그 메일함을 지금 가진 사람이라는 확인이다.
 * 코드·횟수는 Redis 에만 있고 DB 트랜잭션과 묶이지 않는다. 메일은 서비스 간 메시지가 아니라 outbox 를 거치지 않는다
 */
@Service
public class EmailVerificationService implements SendEmailCodeUseCase {

    private final EmailCodePort codes;
    private final RateLimitPort limits;
    private final MailSenderPort mail;
    private final EmailVerificationPolicy policy;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public EmailVerificationService(
            EmailCodePort codes,
            RateLimitPort limits,
            MailSenderPort mail,
            EmailVerificationPolicy policy,
            Clock clock) {
        this.codes = codes;
        this.limits = limits;
        this.mail = mail;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    public boolean enabled() {
        return policy.enabled();
    }

    @Override
    public void sendSignUpCode(SendEmailCodeCommand command) {
        EmailAddress email = EmailAddress.of(command.email());
        send(
                EmailCodePurpose.SIGNUP,
                email,
                command.clientIp(),
                (code, ttl) ->
                        new Mail(email.value(), "[klmin.dev] 인증 코드 " + code, """
                        klmin.dev 가입 인증 코드: %s

                        %d분 안에 가입 화면에 입력해 주세요.
                        직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                        """.formatted(code, ttl.toMinutes())));
    }

    /** 코드를 만들어 저장하고 {@code compose}(코드, 수명)가 쓴 메일을 보낸다. 횟수 제한은 용도가 달라도 함께 센다 */
    void send(
            EmailCodePurpose purpose, EmailAddress email, String clientIp, BiFunction<String, Duration, Mail> compose) {
        if (!policy.enabled()) {
            throw new EmailVerificationDisabledException();
        }
        String resend = "resend:" + purpose + ":" + email.value();
        // 다시 보내기 간격을 먼저 본다. 급하게 두 번 누른 것이 아래 횟수를 쓰지 않게
        acquire(resend, 1, policy.resendInterval());
        acquire("client:" + clientIp, policy.maxSendsPerClient(), policy.sendWindow());
        acquire("email:" + email.value(), policy.maxSendsPerEmail(), policy.sendWindow());

        String code = "%06d".formatted(random.nextInt(1_000_000));
        codes.save(key(purpose, email), hash(purpose, email, code), policy.codeTtl());
        try {
            mail.send(compose.apply(code, policy.codeTtl()));
        } catch (MailNotSentException e) {
            limits.reset(resend); // 못 받았으니 기다리지 않고 다시 보낼 수 있게
            throw e;
        }
    }

    /** 코드를 확인하고 쓴다(한 번만). 틀리면 {@link InvalidEmailCodeException} */
    VerifiedEmail verify(EmailCodePurpose purpose, String rawEmail, String code) {
        EmailAddress email = EmailAddress.of(rawEmail);
        String entered = code == null ? "" : code.strip();
        if (!codes.consume(key(purpose, email), hash(purpose, email, entered), policy.maxTries())) {
            throw new InvalidEmailCodeException();
        }
        return new VerifiedEmail(email, clock.instant());
    }

    private void acquire(String key, int limit, Duration window) {
        limits.acquire(key, limit, window).ifPresent(retryAfter -> {
            throw new EmailCodeThrottledException(retryAfter);
        });
    }

    private static String key(EmailCodePurpose purpose, EmailAddress email) {
        return purpose + ":" + email.value();
    }

    /** 저장소를 들여다봐도 코드가 바로 보이지 않게. 경우의 수가 적어 비밀을 지키는 것은 짧은 수명과 횟수 제한이다 */
    private static String hash(EmailCodePurpose purpose, EmailAddress email, String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((key(purpose, email) + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
