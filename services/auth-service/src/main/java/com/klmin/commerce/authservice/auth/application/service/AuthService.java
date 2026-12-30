package com.klmin.commerce.authservice.auth.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.LoginLockedException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticateCommand;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticateUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.TokenClaimsUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.LoginAttemptPort;
import com.klmin.commerce.authservice.auth.application.port.out.PasswordHasher;
import com.klmin.commerce.authservice.auth.application.port.out.UserEventPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailCodePurpose;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.PasswordPolicy;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원가입, SAS 로그인 폼의 자격 확인(실패 제한), 토큰 클레임 (ADR 0017). 토큰 발급·갱신·로그아웃은 SAS 가 한다.
 * 회원은 DB, 로그인 실패 횟수는 Redis 에 둔다.
 */
@Service
public class AuthService implements SignUpUseCase, AuthenticateUseCase, TokenClaimsUseCase {

    private final UserPort users;
    private final PasswordHasher passwordHasher;
    private final LoginAttemptPort loginAttempts;
    private final UserEventPort userEvents;
    private final EmailVerificationService emailVerification;
    private final AuthPolicy policy;
    private final String bootstrapAdminLoginId;
    private final Clock clock;

    public AuthService(
            UserPort users,
            PasswordHasher passwordHasher,
            LoginAttemptPort loginAttempts,
            UserEventPort userEvents,
            EmailVerificationService emailVerification,
            AuthPolicy policy,
            @Value("${auth.bootstrap-admin.login-id}") String bootstrapAdminLoginId,
            Clock clock) {
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.loginAttempts = loginAttempts;
        this.userEvents = userEvents;
        this.emailVerification = emailVerification;
        this.policy = policy;
        this.bootstrapAdminLoginId = User.normalizeLoginId(bootstrapAdminLoginId);
        this.clock = clock;
    }

    @Override
    @Transactional
    public UUID signUp(SignUpCommand command) {
        PasswordPolicy.validate(command.password());
        // id 는 앱이 만든다(UUIDv7, ADR 0018). DB 시퀀스가 없어 저장 전에 정해진다
        User user = User.register(
                UserId.of(UuidCreator.getTimeOrderedEpoch()),
                command.loginId(),
                passwordHasher.hash(command.password()),
                Nickname.random(ThreadLocalRandom.current()),
                clock.instant());
        // 첫 최고 관리자의 아이디는 아직 만들기 전에도 남이 차지하지 못한다 (ADR 0066)
        if (user.loginId().equals(bootstrapAdminLoginId)
                || users.findByLoginId(user.loginId()).isPresent()) {
            throw new DuplicateLoginIdException();
        }
        // 코드는 한 번만 쓸 수 있으므로 다른 입력을 모두 확인한 뒤에 쓴다(아이디가 겹치면 같은 코드로 다시 가입할 수 있게)
        if (emailVerification.enabled()) {
            user = user.withEmail(
                    emailVerification.verify(EmailCodePurpose.SIGNUP, command.email(), command.emailCode()));
            // 코드를 맞힌 뒤 = 그 메일함 주인에게만 이미 가입된 이메일이라고 알린다 (ADR 0044 3절)
            if (users.findByEmail(user.email().address()).isPresent()) {
                throw new DuplicateEmailException();
            }
        }
        UUID userId = users.save(user).id().value();
        // 사용자 저장 + UserRegistered outbox = 한 트랜잭션. 가입이 롤백되면 이벤트도 없다 (point 가 계정을 만든다)
        userEvents.userRegistered(userId, user.createdAt());
        return userId;
    }

    /**
     * SAS 로그인 폼. 없는 아이디·틀린 비밀번호·정지 계정을 응답으로 구분하지 않는다. 실패는 두 단위로 센다 (ADR 0032).
     * <ul>
     *   <li>아이디 + 클라이언트(IP): {@code loginMaxFailures} 번이면 그 클라이언트에서만 그 아이디를 {@code loginLock} 동안 잠근다.
     *       남이 다른 곳에서 틀려도 내 클라이언트의 로그인은 막히지 않는다</li>
     *   <li>아이디 전체: {@code accountMaxFailures} 번이면 모든 클라이언트에서 잠근다(여러 IP 로 나눈 대입). 성공해도 지우지 않는다
     *       (공격자의 시도를 사용자의 성공이 지우지 않게, 창이 끝나면 사라진다)</li>
     * </ul>
     * 잠기면 맞는 비밀번호도 거부한다. 성공하면 그 클라이언트의 실패만 지운다
     */
    // 트랜잭션 없이: 조회 한 번뿐이고, 비밀번호 해시 비교·Redis 동안 DB 연결을 쥐고 있지 않게
    @Override
    public AuthenticatedUserResult authenticate(AuthenticateCommand command) {
        return claimsOf(verifyCredentials(command.loginId(), command.password(), command.clientIp()));
    }

    @Override
    public AuthenticatedUserResult currentClaims(UUID userId) {
        return claimsOf(
                users.findById(UserId.of(userId)).filter(User::isActive).orElseThrow(InvalidCredentialsException::new));
    }

    static AuthenticatedUserResult claimsOf(User user) {
        return new AuthenticatedUserResult(
                user.id().value(),
                user.loginId(),
                user.nickname().value(),
                user.roles().stream().map(Enum::name).collect(Collectors.toSet()));
    }

    private User verifyCredentials(String rawLoginId, String password, String clientIp) {
        String loginId = User.normalizeLoginId(rawLoginId);
        String account = accountKey(loginId);
        String client = clientKey(loginId, clientIp);
        Optional<Duration> locked = loginAttempts
                .lockedFor(account, policy.accountMaxFailures())
                .or(() -> loginAttempts.lockedFor(client, policy.loginMaxFailures()));
        if (locked.isPresent()) {
            throw new LoginLockedException(locked.get());
        }
        Optional<User> found = users.findByLoginId(loginId);
        boolean passwordMatches;
        if (found.isPresent()) {
            passwordMatches = passwordHasher.matches(password, found.get().passwordHash());
        } else {
            passwordHasher.matchAgainstDummy(password);
            passwordMatches = false;
        }
        if (!passwordMatches || !found.get().isActive()) {
            loginAttempts.recordFailure(client, policy.loginLock());
            loginAttempts.recordFailure(account, policy.loginLock());
            throw new InvalidCredentialsException();
        }
        loginAttempts.reset(client);
        return found.get();
    }

    /**
     * 아이디 전체. 로그인 시도 값은 공백만 지운 원문이라 아무 글자나 올 수 있다. 접두어를 나눠 어떤 아이디도
     * 다른 사람의 클라이언트 키({@code client:...})와 겹치지 않게 한다
     */
    static String accountKey(String loginId) {
        return "account:" + loginId;
    }

    /** 아이디 + 클라이언트. IP 에는 '|' 가 없어 첫 '|' 뒤가 아이디다 */
    static String clientKey(String loginId, String clientIp) {
        return "client:" + (clientIp == null || clientIp.isBlank() ? "unknown" : clientIp) + "|" + loginId;
    }
}
