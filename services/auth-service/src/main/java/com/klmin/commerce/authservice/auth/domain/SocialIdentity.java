package com.klmin.commerce.authservice.auth.domain;

import java.util.Objects;

/** 회사가 확인해 준 사용자. 이메일은 바뀔 수 있어 식별에 쓰지 않는다 (ADR 0044 2절) */
public record SocialIdentity(SocialProvider provider, String subject) {

    public SocialIdentity {
        Objects.requireNonNull(provider, "provider");
        if (subject == null || subject.isBlank() || subject.length() > 255) {
            throw new IllegalArgumentException("소셜 사용자 id 는 1~255자다");
        }
    }
}
