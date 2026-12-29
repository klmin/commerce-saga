package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.out.EmailCodePort;
import com.klmin.commerce.authservice.auth.application.port.out.LoginAttemptPort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import com.klmin.commerce.authservice.auth.application.port.out.PasswordHasher;
import com.klmin.commerce.authservice.auth.application.port.out.RateLimitPort;
import com.klmin.commerce.authservice.auth.application.port.out.SocialIdentityPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** AuthService 단위 테스트용 인메모리 포트 구현 */
final class InMemoryAuthPorts {

    private InMemoryAuthPorts() {}

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }

    static final class Users implements UserPort {
        final Map<UserId, User> byId = new HashMap<>();

        @Override
        public User save(User user) {
            if (findByLoginId(user.loginId())
                    .filter(owner -> !owner.id().equals(user.id()))
                    .isPresent()) {
                throw new DuplicateLoginIdException();
            }
            byId.put(user.id(), user);
            return user;
        }

        @Override
        public Optional<User> findByLoginId(String loginId) {
            return byId.values().stream()
                    .filter(u -> u.loginId() != null && u.loginId().equals(loginId))
                    .findFirst();
        }

        @Override
        public Optional<User> findByEmail(EmailAddress email) {
            return byId.values().stream()
                    .filter(u -> u.email() != null && u.email().address().equals(email))
                    .findFirst();
        }

        @Override
        public Optional<User> findById(UserId id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public boolean existsByRole(Role role) {
            return byId.values().stream().anyMatch(u -> u.roles().contains(role));
        }

        @Override
        public Optional<User> findByIdForUpdate(UserId id) {
            return findById(id);
        }
    }

    static final class SocialIdentities implements SocialIdentityPort {
        final Map<SocialIdentity, UserId> linked = new HashMap<>();
        private final Map<SocialIdentity, Instant> linkedAts = new HashMap<>();

        @Override
        public Optional<UserId> findUser(SocialIdentity identity) {
            return Optional.ofNullable(linked.get(identity));
        }

        @Override
        public void link(SocialIdentity identity, UserId userId, Instant linkedAt) {
            if (linked.putIfAbsent(identity, userId) != null) {
                throw new DuplicateSocialIdentityException();
            }
            linkedAts.put(identity, linkedAt);
        }

        @Override
        public Map<SocialProvider, Instant> findProviders(UserId userId) {
            Map<SocialProvider, Instant> providers = new java.util.EnumMap<>(SocialProvider.class);
            linked.forEach((identity, owner) -> {
                if (owner.equals(userId)) {
                    providers.put(identity.provider(), linkedAts.get(identity));
                }
            });
            return providers;
        }

        @Override
        public void unlink(UserId userId, SocialProvider provider) {
            linked.entrySet()
                    .removeIf(e -> e.getValue().equals(userId) && e.getKey().provider() == provider);
        }
    }

    static final class EmailCodes implements EmailCodePort {
        private record Entry(String hash, Instant expiresAt, int tries) {}

        private final Clock clock;
        private final Map<String, Entry> entries = new HashMap<>();

        EmailCodes(Clock clock) {
            this.clock = clock;
        }

        @Override
        public void save(String key, String codeHash, Duration ttl) {
            entries.put(key, new Entry(codeHash, clock.instant().plus(ttl), 0));
        }

        @Override
        public boolean consume(String key, String codeHash, int maxTries) {
            Entry entry = entries.remove(key);
            if (entry == null || !clock.instant().isBefore(entry.expiresAt())) {
                return false;
            }
            if (entry.hash().equals(codeHash)) {
                return true;
            }
            if (entry.tries() + 1 < maxTries) {
                entries.put(key, new Entry(entry.hash(), entry.expiresAt(), entry.tries() + 1));
            }
            return false;
        }
    }

    static final class RateLimits implements RateLimitPort {
        private final Clock clock;
        private final Map<String, Integer> used = new HashMap<>();
        private final Map<String, Instant> windowEnds = new HashMap<>();

        RateLimits(Clock clock) {
            this.clock = clock;
        }

        @Override
        public Optional<Duration> acquire(String key, int limit, Duration window) {
            Instant end = windowEnds.get(key);
            if (end != null && !clock.instant().isBefore(end)) {
                reset(key);
            }
            if (used.getOrDefault(key, 0) >= limit) {
                return Optional.of(Duration.between(clock.instant(), windowEnds.get(key)));
            }
            if (used.merge(key, 1, Integer::sum) == 1) {
                windowEnds.put(key, clock.instant().plus(window));
            }
            return Optional.empty();
        }

        @Override
        public void reset(String key) {
            used.remove(key);
            windowEnds.remove(key);
        }
    }

    static final class Mailbox implements MailSenderPort {
        final List<Mail> sent = new ArrayList<>();
        boolean down;

        @Override
        public void send(Mail mail) {
            if (down) {
                throw new MailNotSentException(new IllegalStateException("SMTP 연결 실패"));
            }
            sent.add(mail);
        }

        String lastCode() {
            return sent.getLast().subject().replaceAll("\\D", "");
        }
    }

    /** 발행한 회원 이벤트를 기록한다 (outbox 대역) */
    static final class UserEvents implements com.klmin.commerce.authservice.auth.application.port.out.UserEventPort {
        final java.util.List<String> log = new java.util.ArrayList<>();

        @Override
        public void userRegistered(UUID userId, Instant registeredAt) {
            log.add("UserRegistered:" + userId + "@" + registeredAt);
        }
    }

    static final class Hasher implements PasswordHasher {
        int dummyMatches;

        @Override
        public String hash(String rawPassword) {
            return "hashed:" + rawPassword;
        }

        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            return passwordHash.equals("hashed:" + rawPassword);
        }

        @Override
        public void matchAgainstDummy(String rawPassword) {
            dummyMatches++;
        }
    }

    static final class LoginAttempts implements LoginAttemptPort {
        private final Clock clock;
        private final Map<String, Integer> failures = new HashMap<>();
        private final Map<String, Instant> windowEnds = new HashMap<>();

        LoginAttempts(Clock clock) {
            this.clock = clock;
        }

        @Override
        public Optional<Duration> lockedFor(String loginId, int maxFailures) {
            expire(loginId);
            if (failures.getOrDefault(loginId, 0) < maxFailures) {
                return Optional.empty();
            }
            return Optional.of(Duration.between(clock.instant(), windowEnds.get(loginId)));
        }

        @Override
        public void recordFailure(String loginId, Duration window) {
            expire(loginId);
            if (failures.merge(loginId, 1, Integer::sum) == 1) {
                windowEnds.put(loginId, clock.instant().plus(window));
            }
        }

        @Override
        public void reset(String loginId) {
            failures.remove(loginId);
            windowEnds.remove(loginId);
        }

        private void expire(String loginId) {
            Instant end = windowEnds.get(loginId);
            if (end != null && !clock.instant().isBefore(end)) {
                reset(loginId);
            }
        }
    }
}
