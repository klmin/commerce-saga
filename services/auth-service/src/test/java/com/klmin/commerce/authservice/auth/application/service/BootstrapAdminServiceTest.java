package com.klmin.commerce.authservice.auth.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BootstrapAdminServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");

    private final InMemoryAuthPorts.Users users = new InMemoryAuthPorts.Users();
    private final InMemoryAuthPorts.UserEvents events = new InMemoryAuthPorts.UserEvents();
    private final BootstrapAdminService service =
            new BootstrapAdminService(users, new InMemoryAuthPorts.Hasher(), events, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void 최고_관리자가_없으면_관리자_역할까지_함께_만들고_다시_불러도_하나다() {
        assertThat(service.createIfAbsent("Admin", "password1")).isTrue();
        assertThat(service.createIfAbsent("other", "password2")).isFalse();

        assertThat(users.byId).hasSize(1);
        User admin = users.findByLoginId("admin").orElseThrow();
        assertThat(admin.roles()).containsExactlyInAnyOrder(Role.USER, Role.ADMIN, Role.SUPER_ADMIN);
        assertThat(admin.passwordHash()).isEqualTo("hashed:password1");
        assertThat(events.log).containsExactly("UserRegistered:" + admin.id().value() + "@" + NOW);
    }

    @Test
    void 같은_아이디의_회원이_있으면_승격하지도_비밀번호를_바꾸지도_않는다() {
        User member =
                User.register(UserId.of(UUID.randomUUID()), "admin", "hashed:mine", new Nickname("느긋한고래4821"), NOW);
        users.save(member);

        assertThatThrownBy(() -> service.createIfAbsent("admin", "password1"))
                .isInstanceOf(DuplicateLoginIdException.class);

        assertThat(users.byId.values()).containsExactly(member);
        assertThat(events.log).isEmpty();
    }

    @Test
    void 비밀번호와_아이디는_가입_규칙을_따른다() {
        assertThatThrownBy(() -> service.createIfAbsent("admin", "short"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> service.createIfAbsent("no spaces", "password1"))
                .isInstanceOf(DomainValidationException.class);
        assertThat(users.byId).isEmpty();
    }
}
