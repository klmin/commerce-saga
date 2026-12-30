package com.klmin.commerce.authservice.auth.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.LoginLockedException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticateCommand;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.out.LoginAttemptPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.UserStatus;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 가입, SAS 로그인 폼의 자격 확인·실패 제한, 토큰 클레임 */
class AuthServiceTest {

    private static final AuthPolicy POLICY = new AuthPolicy(5, Duration.ofMinutes(15), 12);

    private InMemoryAuthPorts.MutableClock clock;
    private InMemoryAuthPorts.Users users;
    private InMemoryAuthPorts.Hasher hasher;
    private InMemoryAuthPorts.UserEvents events;
    private InMemoryAuthPorts.EmailCodes codes;
    private InMemoryAuthPorts.RateLimits limits;
    private InMemoryAuthPorts.Mailbox mailbox;
    private AuthService service;

    @BeforeEach
    void setUp() {
        clock = new InMemoryAuthPorts.MutableClock(Instant.parse("2026-11-23T00:00:00Z"));
        users = new InMemoryAuthPorts.Users();
        hasher = new InMemoryAuthPorts.Hasher();
        events = new InMemoryAuthPorts.UserEvents();
        codes = new InMemoryAuthPorts.EmailCodes(clock);
        limits = new InMemoryAuthPorts.RateLimits(clock);
        mailbox = new InMemoryAuthPorts.Mailbox();
        service = new AuthService(
                users,
                hasher,
                new InMemoryAuthPorts.LoginAttempts(clock),
                events,
                emailVerification(false),
                POLICY,
                "Orderly_Owner",
                clock);
    }

    private AuthenticatedUserResult login(String loginId, String password) {
        return login(loginId, password, "203.0.113.1");
    }

    private AuthenticatedUserResult login(String loginId, String password, String clientIp) {
        return service.authenticate(new AuthenticateCommand(loginId, password, clientIp));
    }

    @Test
    void 가입하면_비밀번호는_해시로_저장되고_같은_아이디는_대소문자_달라도_거부() {
        UUID id = service.signUp(new SignUpCommand("Alice", "password1", null, null));

        assertThat(id.version()).isEqualTo(7); // 앱이 만든 UUIDv7 (ADR 0018)
        assertThat(users.findById(UserId.of(id)).orElseThrow().passwordHash()).isEqualTo("hashed:password1");
        assertThatThrownBy(() -> service.signUp(new SignUpCommand("ALICE", "password2", null, null)))
                .isInstanceOf(DuplicateLoginIdException.class);
        assertThatThrownBy(() -> service.signUp(new SignUpCommand("bobby", "short", null, null)))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 첫_최고_관리자의_아이디로는_만들기_전에도_가입하지_못한다() {
        assertThatThrownBy(() -> service.signUp(new SignUpCommand("orderly_OWNER", "password1", null, null)))
                .isInstanceOf(DuplicateLoginIdException.class);

        assertThat(users.byId).isEmpty();
        assertThat(events.log).isEmpty();
    }

    @Test
    void 가입에_성공했을_때만_UserRegistered_를_한_번_남긴다() {
        UUID id = service.signUp(new SignUpCommand("carol", "password1", null, null));

        assertThatThrownBy(() -> service.signUp(new SignUpCommand("carol", "password2", null, null)))
                .isInstanceOf(DuplicateLoginIdException.class);
        assertThatThrownBy(() -> service.signUp(new SignUpCommand("dave", "short", null, null)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(events.log).containsExactly("UserRegistered:" + id + "@2026-11-23T00:00:00Z");
    }

    @Test
    void 로그인_확인은_토큰을_만들지_않고_userId_와_역할만_돌려준다() {
        UUID id = service.signUp(new SignUpCommand("alice", "password1", null, null));

        AuthenticatedUserResult user = login("ALICE", "password1");

        assertThat(user.userId()).isEqualTo(id);
        assertThat(user.roles()).containsExactly("USER");
        // 화면에 보일 이름은 아이디가 아니라 가입할 때 만든 무작위 닉네임
        assertThat(user.nickname()).matches("[가-힣]+[0-9]{4}");
    }

    @Test
    void 없는_아이디와_틀린_비밀번호는_같은_예외이고_없는_아이디도_해시_비교_시간을_쓴다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));

        assertThatThrownBy(() -> login("alice", "wrong-pass")).isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> login("nobody", "password1")).isInstanceOf(InvalidCredentialsException.class);
        assertThat(hasher.dummyMatches).isEqualTo(1);
    }

    @Test
    void 정지된_계정은_비밀번호가_맞아도_로그인_실패() {
        UUID id = service.signUp(new SignUpCommand("alice", "password1", null, null));
        suspend(id);

        assertThatThrownBy(() -> login("alice", "password1")).isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void 다섯_번_틀리면_잠겨_맞는_비밀번호도_거부하고_잠금이_풀리면_다시_로그인() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> login("alice", "wrong-pass")).isInstanceOf(InvalidCredentialsException.class);
            clock.advance(Duration.ofSeconds(10));
        }

        assertThatThrownBy(() -> login("alice", "password1"))
                .isInstanceOf(LoginLockedException.class)
                .satisfies(e -> assertThat(((LoginLockedException) e).retryAfter())
                        .isEqualTo(Duration.ofMinutes(15).minusSeconds(50)));

        clock.advance(Duration.ofMinutes(15));
        assertThat(login("alice", "password1").roles()).containsExactly("USER");
    }

    @Test
    void 남이_다른_IP_에서_다섯_번_틀려도_내_IP_에서는_로그인된다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> login("alice", "wrong-pass", "198.51.100.7"))
                    .isInstanceOf(InvalidCredentialsException.class);
        }

        assertThatThrownBy(() -> login("alice", "password1", "198.51.100.7")).isInstanceOf(LoginLockedException.class);
        assertThat(login("alice", "password1", "203.0.113.1").roles()).containsExactly("USER");
    }

    @Test
    void 여러_IP_로_나눠_틀려도_아이디_전체_문턱을_넘으면_모든_IP_에서_잠긴다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        for (int i = 0; i < 12; i++) {
            String ip = "198.51.100." + (i / 4); // IP 마다 4번(클라이언트 문턱 5 아래)
            assertThatThrownBy(() -> login("alice", "wrong-pass", ip)).isInstanceOf(InvalidCredentialsException.class);
        }

        assertThatThrownBy(() -> login("alice", "password1", "203.0.113.1")).isInstanceOf(LoginLockedException.class);
        clock.advance(Duration.ofMinutes(15));
        assertThat(login("alice", "password1", "203.0.113.1").roles()).containsExactly("USER");
    }

    @Test
    void 성공은_그_IP_의_실패만_지우고_아이디_전체_횟수는_남긴다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        for (int i = 0; i < 8; i++) {
            String ip = "198.51.100." + (i / 4);
            assertThatThrownBy(() -> login("alice", "wrong-pass", ip)).isInstanceOf(InvalidCredentialsException.class);
        }
        login("alice", "password1", "203.0.113.1");
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> login("alice", "wrong-pass", "198.51.100.9"))
                    .isInstanceOf(InvalidCredentialsException.class);
        }

        // 8 + 4 = 12: 사용자의 성공이 공격 시도를 지우지 않는다
        assertThatThrownBy(() -> login("alice", "password1", "203.0.113.1")).isInstanceOf(LoginLockedException.class);
    }

    @Test
    void 성공하면_실패_횟수가_초기화된다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> login("alice", "wrong-pass")).isInstanceOf(InvalidCredentialsException.class);
        }
        login("alice", "password1");
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> login("alice", "wrong-pass")).isInstanceOf(InvalidCredentialsException.class);
        }

        assertThat(login("alice", "password1").roles()).containsExactly("USER");
    }

    @Test
    void 토큰_클레임은_지금_역할을_읽고_정지된_사용자는_거절한다() {
        UUID id = service.signUp(new SignUpCommand("alice", "password1", null, null));
        assertThat(service.currentClaims(id).roles()).containsExactly("USER");

        suspend(id);
        assertThatThrownBy(() -> service.currentClaims(id)).isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.currentClaims(UUID.randomUUID()))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void 잠금을_확인할_수_없으면_로그인을_통과시키지_않는다() {
        service.signUp(new SignUpCommand("erin", "password1", null, null));
        // 실패 횟수 저장소(Redis)가 멈춘 상황 (ADR 0036): 확인이 오류면 비밀번호가 맞아도 로그인되지 않는다(fail-closed).
        // 오류는 그대로 올라가 auth-service 가 503 으로 답한다(SessionStoreUnavailable)
        RuntimeException redisDown = new IllegalStateException("Redis 를 쓸 수 없음");
        LoginAttemptPort unavailable = new LoginAttemptPort() {
            @Override
            public Optional<Duration> lockedFor(String attemptKey, int maxFailures) {
                throw redisDown;
            }

            @Override
            public void recordFailure(String attemptKey, Duration window) {
                throw redisDown;
            }

            @Override
            public void reset(String attemptKey) {
                throw redisDown;
            }
        };
        AuthService down = new AuthService(
                users, hasher, unavailable, events, emailVerification(false), POLICY, "Orderly_Owner", clock);

        assertThatThrownBy(() -> down.authenticate(new AuthenticateCommand("erin", "password1", "203.0.113.1")))
                .isSameAs(redisDown);
        assertThatThrownBy(() -> down.authenticate(new AuthenticateCommand("erin", "wrong-pass", "203.0.113.1")))
                .isSameAs(redisDown);
    }

    @Test
    void 이메일_인증을_켜면_맞는_코드로만_가입하고_인증한_이메일이_남는다() {
        AuthService verified = verifiedService();
        String code = sendCode("Alice@Example.com");

        assertThatThrownBy(() ->
                        verified.signUp(new SignUpCommand("alice", "password1", "alice@example.com", wrong(code))))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThatThrownBy(() -> verified.signUp(new SignUpCommand("alice", "password1", null, null)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(users.byId).isEmpty();
        assertThat(events.log).isEmpty();

        UUID id = verified.signUp(new SignUpCommand("alice", "password1", " ALICE@example.com ", code));
        assertThat(users.findById(UserId.of(id)).orElseThrow().email())
                .isEqualTo(new VerifiedEmail(new EmailAddress("alice@example.com"), clock.instant()));
    }

    @Test
    void 아이디가_겹치면_코드를_쓰지_않아_같은_코드로_다시_가입할_수_있다() {
        service.signUp(new SignUpCommand("alice", "password1", null, null));
        AuthService verified = verifiedService();
        String code = sendCode("new@example.com");

        assertThatThrownBy(() -> verified.signUp(new SignUpCommand("alice", "password1", "new@example.com", code)))
                .isInstanceOf(DuplicateLoginIdException.class);
        assertThatThrownBy(() -> verified.signUp(new SignUpCommand("alice2", "short", "new@example.com", code)))
                .isInstanceOf(DomainValidationException.class);

        assertThat(verified.signUp(new SignUpCommand("alice2", "password1", "new@example.com", code)))
                .isNotNull();
    }

    @Test
    void 이미_가입된_이메일은_코드를_맞힌_뒤에만_알린다() {
        AuthService verified = verifiedService();
        verified.signUp(new SignUpCommand("alice", "password1", "a@example.com", sendCode("a@example.com")));
        clock.advance(Duration.ofMinutes(1));
        String code = sendCode("a@example.com");

        assertThatThrownBy(
                        () -> verified.signUp(new SignUpCommand("mallory", "password1", "a@example.com", wrong(code))))
                .isInstanceOf(InvalidEmailCodeException.class);
        assertThatThrownBy(() -> verified.signUp(new SignUpCommand("mallory", "password1", "a@example.com", code)))
                .isInstanceOf(DuplicateEmailException.class);
        assertThat(users.byId).hasSize(1);
    }

    private EmailVerificationService emailVerification(boolean enabled) {
        return new EmailVerificationService(
                codes, limits, mailbox, EmailVerificationServiceTest.policy(enabled), clock);
    }

    private AuthService verifiedService() {
        return new AuthService(
                users,
                hasher,
                new InMemoryAuthPorts.LoginAttempts(clock),
                events,
                emailVerification(true),
                POLICY,
                "Orderly_Owner",
                clock);
    }

    private String sendCode(String email) {
        emailVerification(true).sendSignUpCode(new SendEmailCodeCommand(email, "203.0.113.1"));
        return mailbox.lastCode();
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private void suspend(UUID id) {
        User user = users.findById(UserId.of(id)).orElseThrow();
        users.save(new User(
                user.id(),
                user.loginId(),
                user.passwordHash(),
                user.nickname(),
                user.email(),
                user.roles(),
                UserStatus.SUSPENDED,
                user.createdAt(),
                user.updatedAt()));
    }
}
