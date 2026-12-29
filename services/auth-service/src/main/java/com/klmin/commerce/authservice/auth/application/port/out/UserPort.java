package com.klmin.commerce.authservice.auth.application.port.out;

import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.util.Optional;

public interface UserPort {

    /**
     * 아이디가 이미 있으면 {@link com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException},
     * 이메일이 이미 있으면 {@link com.klmin.commerce.authservice.auth.application.DuplicateEmailException}
     */
    User save(User user);

    Optional<User> findByLoginId(String loginId);

    Optional<User> findByEmail(EmailAddress email);

    Optional<User> findById(UserId id);

    boolean existsByRole(Role role);

    /** 트랜잭션이 끝날 때까지 행을 잠근다. {@link #save} 는 회원 전체를 쓰므로 고치기 전에는 이것으로 읽는다 */
    Optional<User> findByIdForUpdate(UserId id);
}
