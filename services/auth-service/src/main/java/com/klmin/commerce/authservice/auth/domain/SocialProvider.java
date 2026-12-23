package com.klmin.commerce.authservice.auth.domain;

import java.util.Locale;

/** 소셜 로그인 회사. {@link #id()} 는 주소({@code /social/callback/google})와 설정 이름에 쓴다 */
public enum SocialProvider {
    GOOGLE, KAKAO, NAVER;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static SocialProvider of(String id) {
        return valueOf(id.toUpperCase(Locale.ROOT));
    }
}
