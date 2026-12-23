package com.klmin.commerce.authservice.auth.application.port.in;

import com.klmin.commerce.authservice.auth.domain.SocialProvider;

import java.time.Instant;
import java.util.Map;

/**
 * @param loginId    소셜로만 가입했으면 null (비밀번호도 없다)
 * @param email      인증한 이메일. 등록하지 않았으면 null
 * @param identities 연결한 소셜 회사와 연결한 때 (연결한 순서)
 */
public record AccountResult(String nickname, String loginId, String email, Map<SocialProvider, Instant> identities) {
}
