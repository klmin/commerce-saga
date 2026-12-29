package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class UserPersistenceAdapter implements UserPort {

    private static final String EMAIL_UNIQUE = "uk_users_email";

    private final UserJpaRepository repository;

    UserPersistenceAdapter(UserJpaRepository repository) {
        this.repository = repository;
    }

    // 같은 아이디·이메일로 동시에 가입하면 먼저 찾아봐도 둘 다 없다고 본다. 유니크 제약이 막고 409 로 바꾼다
    @Override
    public User save(User user) {
        try {
            return repository.saveAndFlush(UserJpaEntity.from(user)).toDomain();
        } catch (DataIntegrityViolationException e) {
            throw EMAIL_UNIQUE.equalsIgnoreCase(constraintOf(e))
                    ? new DuplicateEmailException()
                    : new DuplicateLoginIdException();
        }
    }

    private static String constraintOf(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation ? violation.getConstraintName() : null;
    }

    @Override
    public Optional<User> findByEmail(EmailAddress email) {
        return repository.findByEmail(email.value()).map(UserJpaEntity::toDomain);
    }

    @Override
    public Optional<User> findByLoginId(String loginId) {
        return repository.findByLoginId(loginId).map(UserJpaEntity::toDomain);
    }

    @Override
    public Optional<User> findById(UserId id) {
        return repository.findById(id.value()).map(UserJpaEntity::toDomain);
    }

    @Override
    public boolean existsByRole(Role role) {
        return repository.existsByRole(role);
    }

    @Override
    public Optional<User> findByIdForUpdate(UserId id) {
        return repository.findByIdForUpdate(id.value()).map(UserJpaEntity::toDomain);
    }
}
