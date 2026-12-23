package com.klmin.commerce.authservice.auth.domain;

import com.klmin.commerce.authservice.common.error.DomainValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

/** 이메일 주소. 소문자로 다룬다(한 이메일 한 계정, ADR 0044). 실제로 받는 주소인지는 형식이 아니라 인증 코드가 확인한다 */
public record EmailAddress(String value) {

    private static final int MAX_LENGTH = 254;
    // 제어 문자·공백·꺾쇠·쉼표를 받지 않는다(메일 헤더에 그대로 들어간다)
    private static final Pattern FORMAT = Pattern.compile("[a-z0-9._%+'-]{1,64}@(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");

    public EmailAddress {
        if (value == null || value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
            throw new DomainValidationException("이메일 형식이 맞지 않습니다.");
        }
    }

    public static EmailAddress of(String raw) {
        return new EmailAddress(raw == null ? null : raw.strip().toLowerCase(Locale.ROOT));
    }
}
