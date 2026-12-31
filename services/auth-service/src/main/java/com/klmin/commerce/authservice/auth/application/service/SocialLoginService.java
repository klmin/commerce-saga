package com.klmin.commerce.authservice.auth.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SocialLoginUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SocialSignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import com.klmin.commerce.authservice.auth.application.port.out.SocialIdentityPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserEventPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 소셜 로그인 (ADR 0044 4절) */
@Service
public class SocialLoginService implements SocialLoginUseCase {

    private final UserPort users;
    private final SocialIdentityPort identities;
    private final UserEventPort userEvents;
    private final EmailVerificationService emailVerification;
    private final Clock clock;

    public SocialLoginService(
            UserPort users,
            SocialIdentityPort identities,
            UserEventPort userEvents,
            EmailVerificationService emailVerification,
            Clock clock) {
        this.users = users;
        this.identities = identities;
        this.userEvents = userEvents;
        this.emailVerification = emailVerification;
        this.clock = clock;
    }

    @Override
    public Optional<AuthenticatedUserResult> findMember(SocialIdentity identity) {
        return identities.findUser(identity).map(userId -> activeClaims(users.findById(userId)));
    }

    /** 코드를 남에게 넘기면 그 사람의 소셜 계정이 내 계정에 붙는다. 무엇에 쓰는 코드인지 메일에 밝힌다 */
    @Override
    public void sendCode(SendEmailCodeCommand command) {
        EmailAddress email = EmailAddress.of(command.email());
        emailVerification.send(
                EmailCodePurpose.SOCIAL,
                email,
                command.clientIp(),
                (code, ttl) -> new Mail(
                        email.value(), "[klmin.dev] 소셜 로그인 인증 코드 " + code, """
                        klmin.dev 소셜 로그인 인증 코드: %s

                        %d분 안에 소셜 로그인 화면에 입력해 주세요.
                        이 이메일로 가입한 계정이 있으면 소셜 계정을 그 계정에 연결할 수 있습니다. 코드를 다른 사람에게 알려 주지 마세요.
                        직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                        """.formatted(code, ttl.toMinutes())));
    }

    @Override
    public VerifiedEmail verifyEmail(String email, String code) {
        return emailVerification.verify(EmailCodePurpose.SOCIAL, email, code);
    }

    @Override
    public boolean isRegistered(EmailAddress email) {
        return users.findByEmail(email).isPresent();
    }

    /** 회원 + 소셜 계정 + UserRegistered outbox = 한 트랜잭션. 동시에 두 번 와도 유니크 제약이 하나만 남긴다 */
    @Override
    @Transactional
    public AuthenticatedUserResult signUp(SocialSignUpCommand command) {
        Nickname nickname = Nickname.chosen(command.nickname());
        if (isRegistered(command.email().address())) {
            throw new DuplicateEmailException();
        }
        Instant now = clock.instant();
        User user = users.save(
                User.registerSocial(UserId.of(UuidCreator.getTimeOrderedEpoch()), nickname, command.email(), now));
        identities.link(command.identity(), user.id(), now);
        userEvents.userRegistered(user.id().value(), user.createdAt());
        return AuthService.claimsOf(user);
    }

    @Override
    @Transactional
    public AuthenticatedUserResult link(SocialIdentity identity, VerifiedEmail email) {
        Optional<User> member = users.findByEmail(email.address());
        AuthenticatedUserResult claims = activeClaims(member);
        identities.link(identity, UserId.of(claims.userId()), clock.instant());
        return claims;
    }

    private static AuthenticatedUserResult activeClaims(Optional<User> user) {
        return user.filter(User::isActive).map(AuthService::claimsOf).orElseThrow(InvalidCredentialsException::new);
    }
}
