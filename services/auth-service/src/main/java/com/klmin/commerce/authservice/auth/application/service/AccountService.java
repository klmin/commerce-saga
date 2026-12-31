package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.AccountNotFoundException;
import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.EmailAlreadyRegisteredException;
import com.klmin.commerce.authservice.auth.application.LastLoginMethodException;
import com.klmin.commerce.authservice.auth.application.SocialProviderAlreadyLinkedException;
import com.klmin.commerce.authservice.auth.application.port.in.AccountResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAccountUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import com.klmin.commerce.authservice.auth.application.port.out.SocialIdentityPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가입한 회원의 정보와 로그인 수단을 고친다 (ADR 0044 5절). 고칠 때는 늘 회원 행을 먼저 잠근다: 동시에 온 다른 변경(비밀번호 재설정 등)을
 * 옛 값으로 덮어쓰지 않고, 로그인 수단 둘을 동시에 해제해 하나도 남지 않는 일이 없다
 */
@Service
public class AccountService implements ManageAccountUseCase {

    private final UserPort users;
    private final SocialIdentityPort identities;
    private final EmailVerificationService emailVerification;
    private final Clock clock;

    public AccountService(
            UserPort users, SocialIdentityPort identities, EmailVerificationService emailVerification, Clock clock) {
        this.users = users;
        this.identities = identities;
        this.emailVerification = emailVerification;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public AccountResult account(UUID userId) {
        User user = active(users.findById(UserId.of(userId)));
        return new AccountResult(
                user.nickname().value(),
                user.loginId(),
                user.email() == null ? null : user.email().address().value(),
                identities.findProviders(user.id()));
    }

    @Override
    @Transactional
    public String changeNickname(UUID userId, String nickname) {
        Nickname chosen = Nickname.chosen(nickname);
        users.save(lock(userId).withNickname(chosen, clock.instant()));
        return chosen.value();
    }

    /** 코드를 남에게 넘기면 그 사람의 계정에 내 이메일이 등록된다. 무엇에 쓰는 코드인지 메일에 밝힌다 */
    @Override
    public void sendEmailCode(UUID userId, SendEmailCodeCommand command) {
        requireNoEmail(active(users.findById(UserId.of(userId))));
        EmailAddress email = EmailAddress.of(command.email());
        emailVerification.send(
                EmailCodePurpose.ACCOUNT,
                email,
                command.clientIp(),
                (code, ttl) -> new Mail(
                        email.value(), "[klmin.dev] 이메일 등록 인증 코드 " + code, """
                        klmin.dev 이메일 등록 인증 코드: %s

                        %d분 안에 내 계정 화면에 입력해 주세요.
                        등록한 이메일로 비밀번호를 재설정할 수 있습니다. 코드를 다른 사람에게 알려 주지 마세요.
                        직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                        """.formatted(code, ttl.toMinutes())));
    }

    @Override
    @Transactional
    public void registerEmail(UUID userId, String email, String code) {
        User user = lock(userId);
        requireNoEmail(user);
        VerifiedEmail verified = emailVerification.verify(EmailCodePurpose.ACCOUNT, email, code);
        // 코드를 맞힌 뒤 = 그 메일함 주인에게만 이미 가입된 이메일이라고 알린다 (ADR 0044 3절)
        if (users.findByEmail(verified.address()).isPresent()) {
            throw new DuplicateEmailException();
        }
        users.save(user.withEmail(verified));
    }

    @Override
    @Transactional
    public void linkSocial(UUID userId, SocialIdentity identity) {
        User user = lock(userId);
        Optional<UserId> owner = identities.findUser(identity);
        if (owner.isPresent()) {
            if (owner.get().equals(user.id())) {
                return;
            }
            throw new DuplicateSocialIdentityException();
        }
        if (identities.findProviders(user.id()).containsKey(identity.provider())) {
            throw new SocialProviderAlreadyLinkedException();
        }
        identities.link(identity, user.id(), clock.instant());
    }

    @Override
    @Transactional
    public void unlinkSocial(UUID userId, SocialProvider provider) {
        User user = lock(userId);
        Map<SocialProvider, ?> linked = identities.findProviders(user.id());
        if (!linked.containsKey(provider)) {
            return;
        }
        if (!user.hasPassword() && linked.size() == 1) {
            throw new LastLoginMethodException();
        }
        identities.unlink(user.id(), provider);
    }

    /** 비밀번호 재설정. 원문 규칙과 본인 확인은 {@link PasswordResetService} 가 먼저 한다 */
    @Transactional
    public void changePassword(UserId userId, String passwordHash) {
        User user = users.findByIdForUpdate(userId).orElseThrow(AccountNotFoundException::new);
        users.save(user.withPasswordHash(passwordHash, clock.instant()));
    }

    private User lock(UUID userId) {
        return active(users.findByIdForUpdate(UserId.of(userId)));
    }

    private static User active(Optional<User> user) {
        return user.filter(User::isActive).orElseThrow(AccountNotFoundException::new);
    }

    private static void requireNoEmail(User user) {
        if (user.email() != null) {
            throw new EmailAlreadyRegisteredException();
        }
    }
}
