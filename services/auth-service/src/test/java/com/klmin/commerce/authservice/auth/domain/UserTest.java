package com.klmin.commerce.authservice.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserTest {

    private static final Instant NOW = Instant.parse("2026-11-23T00:00:00Z");
    private static final Nickname NICKNAME = new Nickname("느긋한고래4821");
    private static final UserId ID = UserId.of(UUID.fromString("01900000-0000-7000-8001-000000000007"));

    @Test
    void 새_회원은_USER_역할_하나에_활성이고_아이디는_소문자로_맞춘다() {
        User user = User.register(ID, "  Alice_01 ", "hash", NICKNAME, NOW);

        assertThat(user.loginId()).isEqualTo("alice_01");
        assertThat(user.roles()).containsExactly(Role.USER);
        assertThat(user.isActive()).isTrue();
    }

    @Test
    void 관리자_권한은_주고_뺄_수_있지만_최고_관리자에게서는_뺄_수_없다() {
        User member = User.register(ID, "alice", "hash", NICKNAME, NOW);
        User admin = member.grantAdmin(NOW);
        assertThat(admin.roles()).containsExactlyInAnyOrder(Role.USER, Role.ADMIN);
        assertThat(admin.revokeAdmin(NOW).roles()).containsExactly(Role.USER);
        assertThat(member.revokeAdmin(NOW)).isEqualTo(member);

        User owner = new User(
                ID, "owner", "hash", NICKNAME, null, java.util.Set.of(Role.values()), UserStatus.ACTIVE, NOW, NOW);
        assertThatThrownBy(() -> owner.revokeAdmin(NOW)).isInstanceOf(DomainValidationException.class);
        assertThat(owner.grantAdmin(NOW)).isEqualTo(owner);
    }

    @Test
    void 회원_id_는_비어_있을_수_없다() {
        assertThatThrownBy(() -> User.register(null, "alice", "hash", NICKNAME, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UserId.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void 소셜로_가입한_회원은_아이디와_비밀번호가_없고_둘_중_하나만_있을_수는_없다() {
        VerifiedEmail email = new VerifiedEmail(new EmailAddress("me@example.com"), NOW);
        User user = User.registerSocial(ID, NICKNAME, email, NOW);

        assertThat(user.loginId()).isNull();
        assertThat(user.hasPassword()).isFalse();
        assertThat(user.roles()).containsExactly(Role.USER);
        assertThatThrownBy(() -> user.withPasswordHash("hash", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> User.registerSocial(ID, NICKNAME, null, NOW)).isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "has space", "한글아이디", "dash-not-allowed", "a234567890123456789012345678901"})
    void 아이디_규칙에_맞지_않으면_거부(String loginId) {
        assertThatThrownBy(() -> User.register(ID, loginId, "hash", NICKNAME, NOW))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 비밀번호는_8자_이상_64자_이하_72바이트_이하() {
        PasswordPolicy.validate("12345678");
        PasswordPolicy.validate("a".repeat(64));
        assertThatThrownBy(() -> PasswordPolicy.validate("1234567")).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> PasswordPolicy.validate("a".repeat(65))).isInstanceOf(DomainValidationException.class);
        // 한글 25자 = 75바이트: BCrypt 가 앞 72바이트만 써서 뒤가 무시되므로 거부
        assertThatThrownBy(() -> PasswordPolicy.validate("가".repeat(25))).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> PasswordPolicy.validate(null)).isInstanceOf(DomainValidationException.class);
    }
}
