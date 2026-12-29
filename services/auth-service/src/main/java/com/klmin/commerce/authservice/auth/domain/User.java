package com.klmin.commerce.authservice.auth.domain;

import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 회원 애그리거트. 비밀번호는 해시만 가진다(원문 검증은 {@link PasswordPolicy}).
 *
 * @param id    가입할 때 앱이 만든 UUIDv7 (ADR 0018)
 * @param loginId  로그인 아이디. 소셜로만 가입한 회원은 비밀번호와 함께 없다(null, ADR 0044)
 * @param nickname 화면에 보일 이름
 * @param email 코드로 인증한 이메일. 이메일 인증 전에 가입한 회원은 없다(null, ADR 0044)
 */
public record User(
        UserId id,
        String loginId,
        String passwordHash,
        Nickname nickname,
        VerifiedEmail email,
        Set<Role> roles,
        UserStatus status,
        Instant createdAt,
        Instant updatedAt) {

    private static final Pattern LOGIN_ID = Pattern.compile("[a-z0-9_]{4,30}");

    public User {
        Objects.requireNonNull(id, "id");
        if ((loginId == null) != (passwordHash == null)) {
            throw new IllegalArgumentException("아이디와 비밀번호는 함께 있거나 함께 없어야 한다");
        }
        Objects.requireNonNull(nickname, "nickname");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (roles == null || roles.isEmpty()) {
            throw new IllegalArgumentException("사용자는 역할이 하나 이상 있어야 한다");
        }
        roles = Set.copyOf(roles);
    }

    /** 새 회원. 역할은 USER 하나 */
    public static User register(UserId id, String loginId, String passwordHash, Nickname nickname, Instant now) {
        String normalized = normalizeLoginId(loginId);
        if (!LOGIN_ID.matcher(normalized).matches()) {
            throw new DomainValidationException("아이디는 영문 소문자·숫자·밑줄 4~30자입니다.");
        }
        return new User(
                id, normalized, passwordHash, nickname, null, EnumSet.of(Role.USER), UserStatus.ACTIVE, now, now);
    }

    /** 설정으로 만드는 첫 최고 관리자 (ADR 0066). 아이디 규칙은 가입과 같다 */
    public static User registerSuperAdmin(
            UserId id, String loginId, String passwordHash, Nickname nickname, Instant now) {
        User user = register(id, loginId, passwordHash, nickname, now);
        return new User(
                id, user.loginId, passwordHash, nickname, null, EnumSet.allOf(Role.class), user.status, now, now);
    }

    /** 소셜 로그인으로 가입한 새 회원. 아이디·비밀번호 대신 인증한 이메일이 늘 있다 */
    public static User registerSocial(UserId id, Nickname nickname, VerifiedEmail email, Instant now) {
        Objects.requireNonNull(email, "email");
        return new User(id, null, null, nickname, email, EnumSet.of(Role.USER), UserStatus.ACTIVE, now, now);
    }

    /** 아이디는 대소문자를 구분하지 않는다 (로그인할 때도 같은 규칙으로 바꿔 찾는다) */
    public static String normalizeLoginId(String loginId) {
        return loginId == null ? "" : loginId.strip().toLowerCase(java.util.Locale.ROOT);
    }

    public User withEmail(VerifiedEmail verified) {
        return new User(id, loginId, passwordHash, nickname, verified, roles, status, createdAt, verified.verifiedAt());
    }

    public User withNickname(Nickname chosen, Instant now) {
        return new User(id, loginId, passwordHash, chosen, email, roles, status, createdAt, now);
    }

    /** 새 비밀번호의 해시. 원문 규칙은 {@link PasswordPolicy} 가 먼저 본다 */
    public User withPasswordHash(String newHash, Instant now) {
        return new User(id, loginId, newHash, nickname, email, roles, status, createdAt, now);
    }

    public User grantAdmin(Instant now) {
        return withRoles(EnumSet.of(Role.ADMIN), Set.of(), now);
    }

    /** 최고 관리자는 늘 관리자이기도 하다. 그래서 자기 권한을 빼거나 관리자가 한 명도 남지 않는 일이 없다 (ADR 0067) */
    public User revokeAdmin(Instant now) {
        if (roles.contains(Role.SUPER_ADMIN)) {
            throw new DomainValidationException("최고 관리자의 권한은 뺄 수 없습니다.");
        }
        return withRoles(Set.of(), EnumSet.of(Role.ADMIN), now);
    }

    private User withRoles(Set<Role> added, Set<Role> removed, Instant now) {
        Set<Role> changed = EnumSet.copyOf(roles);
        changed.addAll(added);
        changed.removeAll(removed);
        return new User(id, loginId, passwordHash, nickname, email, changed, status, createdAt, now);
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }
}
