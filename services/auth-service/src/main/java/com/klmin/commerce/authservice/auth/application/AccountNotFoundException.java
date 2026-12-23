package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.NotFoundException;

/** 로그인한 세션은 남아 있지만 회원이 정지됐거나 없다. 401 이면 화면이 로그인을 거쳐 돌아오기를 되풀이하므로 404 로 답한다 */
public class AccountNotFoundException extends NotFoundException {

    public AccountNotFoundException() {
        super("사용할 수 없는 계정입니다.");
    }
}
