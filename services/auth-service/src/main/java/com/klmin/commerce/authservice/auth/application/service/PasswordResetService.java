package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.ResetPasswordCommand;
import com.klmin.commerce.authservice.auth.application.port.in.ResetPasswordUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.out.LoginAttemptPort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import com.klmin.commerce.authservice.auth.application.port.out.PasswordHasher;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.PasswordPolicy;
import com.klmin.commerce.authservice.auth.domain.User;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 비밀번호 찾기 (ADR 0044 6절) */
@Service
public class PasswordResetService implements ResetPasswordUseCase {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    private final UserPort users;
    private final PasswordHasher passwordHasher;
    private final LoginAttemptPort loginAttempts;
    private final EmailVerificationService emailVerification;
    private final DeviceService devices;
    private final AccountService accounts;

    public PasswordResetService(
            UserPort users,
            PasswordHasher passwordHasher,
            LoginAttemptPort loginAttempts,
            EmailVerificationService emailVerification,
            DeviceService devices,
            AccountService accounts) {
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.loginAttempts = loginAttempts;
        this.emailVerification = emailVerification;
        this.devices = devices;
        this.accounts = accounts;
    }

    /**
     * 가입되지 않은 이메일에도 메일을 보낸다. 응답뿐 아니라 걸리는 시간으로도 가입 여부가 드러나지 않고, 다른 이메일로 가입한
     * 사람은 이유를 알 수 있다. 로그인은 아이디로 하므로 가입한 메일함에는 아이디도 함께 알린다
     */
    @Override
    public void sendResetCode(SendEmailCodeCommand command) {
        EmailAddress email = EmailAddress.of(command.email());
        Optional<User> found = users.findByEmail(email);
        if (found.isPresent() && !found.get().hasPassword()) {
            emailVerification.send(
                    EmailCodePurpose.PASSWORD_RESET,
                    email,
                    command.clientIp(),
                    (code, ttl) -> new Mail(email.value(), "[klmin.dev] 비밀번호 재설정 안내", """
                            소셜 로그인으로 가입한 계정이라 비밀번호가 없습니다.

                            로그인 화면에서 가입할 때 쓴 소셜 로그인 버튼을 눌러 주세요.
                            직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                            """));
            return;
        }
        emailVerification.send(
                EmailCodePurpose.PASSWORD_RESET,
                email,
                command.clientIp(),
                (code, ttl) -> found.map(
                                user -> new Mail(email.value(), "[klmin.dev] 비밀번호 재설정 인증 코드 " + code, """
                        klmin.dev 비밀번호 재설정 인증 코드: %s
                        아이디: %s

                        %d분 안에 비밀번호 재설정 화면에 입력해 주세요.
                        직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다. 비밀번호는 바뀌지 않습니다.
                        """.formatted(
                                                code, user.loginId(), ttl.toMinutes())))
                        .orElseGet(() -> new Mail(email.value(), "[klmin.dev] 비밀번호 재설정 안내", """
                        이 이메일로 가입된 klmin.dev 계정이 없습니다.

                        다른 이메일로 가입했는지 확인해 주세요. 이메일을 등록하지 않은 계정은 비밀번호를 재설정할 수 없습니다.
                        직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                        """)));
    }

    /**
     * 트랜잭션으로 묶지 않는다: 코드(Redis)·기기(Redis·Gateway 알림)는 DB 와 함께 롤백되지 않는다. 비밀번호를 먼저 바꾼다.
     * 기기를 먼저 끝내면 그사이 옛 비밀번호로 다시 로그인할 수 있다. 기기를 끝내다 실패하면 오류로 알리고, 새 코드로 다시 하면 남은 기기를 끝낸다
     */
    @Override
    public void reset(ResetPasswordCommand command) {
        // 코드는 한 번만 쓸 수 있으므로 비밀번호 규칙을 먼저 본다
        PasswordPolicy.validate(command.newPassword());
        EmailAddress email = emailVerification
                .verify(EmailCodePurpose.PASSWORD_RESET, command.email(), command.emailCode())
                .address();
        // 가입되지 않았거나 비밀번호가 없는(소셜 전용) 이메일의 코드는 보낸 적이 없다. 우연히 맞혀도 틀린 코드와 같게 답한다
        User user = users.findByEmail(email).filter(User::hasPassword).orElseThrow(InvalidEmailCodeException::new);
        accounts.changePassword(user.id(), passwordHasher.hash(command.newPassword()));
        int ended = devices.logoutAll(user.id().value());
        // 옛 비밀번호를 틀린 횟수로 새 비밀번호의 로그인을 막지 않게
        loginAttempts.reset(AuthService.accountKey(user.loginId()));
        loginAttempts.reset(AuthService.clientKey(user.loginId(), command.clientIp()));
        log.info("비밀번호 재설정: 기기 {}대 로그아웃 (userId={})", ended, user.id().value());
    }
}
