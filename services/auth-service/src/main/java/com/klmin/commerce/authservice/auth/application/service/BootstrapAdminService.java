package com.klmin.commerce.authservice.auth.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.port.in.BootstrapAdminUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.PasswordHasher;
import com.klmin.commerce.authservice.auth.application.port.out.UserEventPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.PasswordPolicy;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Clock;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class BootstrapAdminService implements BootstrapAdminUseCase {

    private final UserPort users;
    private final PasswordHasher passwordHasher;
    private final UserEventPort userEvents;
    private final Clock clock;

    BootstrapAdminService(UserPort users, PasswordHasher passwordHasher, UserEventPort userEvents, Clock clock) {
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.userEvents = userEvents;
        this.clock = clock;
    }

    // 인스턴스 여럿이 동시에 만들면 모두 "없다"고 볼 수 있다. 아이디가 같으므로 유니크 제약이 하나만 남긴다
    @Override
    @Transactional
    public boolean createIfAbsent(String loginId, String rawPassword) {
        if (users.existsByRole(Role.SUPER_ADMIN)) {
            return false;
        }
        PasswordPolicy.validate(rawPassword);
        User admin = User.registerSuperAdmin(
                UserId.of(UuidCreator.getTimeOrderedEpoch()),
                loginId,
                passwordHasher.hash(rawPassword),
                Nickname.random(ThreadLocalRandom.current()),
                clock.instant());
        if (users.findByLoginId(admin.loginId()).isPresent()) {
            throw new DuplicateLoginIdException();
        }
        users.save(admin);
        // 다른 회원과 같이 포인트 계정과 가입 쿠폰을 받는다
        userEvents.userRegistered(admin.id().value(), admin.createdAt());
        return true;
    }
}
