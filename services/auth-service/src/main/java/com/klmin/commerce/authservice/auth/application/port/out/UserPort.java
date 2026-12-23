package com.klmin.commerce.authservice.auth.application.port.out;

import com.klmin.commerce.authservice.auth.domain.EmailAddress;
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
}
