package com.klmin.commerce.authservice.auth.application.port.in;

import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;

/** @param nickname 회원이 정한 이름 (화면이 무작위 이름을 채워 둔다) */
public record SocialSignUpCommand(SocialIdentity identity, VerifiedEmail email, String nickname) {
}
