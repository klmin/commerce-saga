package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

/** 내 계정에서는 회사마다 하나만 연결한다 */
public class SocialProviderAlreadyLinkedException extends ConflictException {

    public SocialProviderAlreadyLinkedException() {
        super("같은 회사의 소셜 계정이 이미 연결돼 있습니다. 해제한 뒤 연결해 주세요.");
    }
}
