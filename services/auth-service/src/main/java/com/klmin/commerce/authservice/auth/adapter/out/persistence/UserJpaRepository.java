package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface UserJpaRepository extends JpaRepository<UserJpaEntity, UUID> {

    Optional<UserJpaEntity> findByLoginId(String loginId);

    Optional<UserJpaEntity> findByEmail(String email);
}
