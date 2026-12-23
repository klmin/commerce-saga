package com.klmin.commerce.authservice.auth.domain;

import java.time.Instant;
import java.util.Objects;

/** 우리가 보낸 코드로 확인한 이메일. 회원에는 이것만 붙인다 (ADR 0044 2절) */
public record VerifiedEmail(EmailAddress address, Instant verifiedAt) {

    public VerifiedEmail {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(verifiedAt, "verifiedAt");
    }
}
