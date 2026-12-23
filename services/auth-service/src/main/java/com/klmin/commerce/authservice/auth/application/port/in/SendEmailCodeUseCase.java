package com.klmin.commerce.authservice.auth.application.port.in;

public interface SendEmailCodeUseCase {

    /** 이메일 인증을 쓰는 환경인가. 가입 화면이 이메일 칸을 보일지 정한다 */
    boolean enabled();

    /** 가입 코드를 보낸다. 이미 가입된 이메일이어도 똑같이 보낸다(가입 여부를 알려 주지 않는다) */
    void sendSignUpCode(SendEmailCodeCommand command);
}
