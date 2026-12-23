package com.klmin.commerce.authservice.auth.application.port.in;

/** 비밀번호 찾기: 인증한 이메일로 코드를 받아 새 비밀번호를 정한다 (ADR 0044 6절) */
public interface ResetPasswordUseCase {

    /**
     * 재설정 코드를 보낸다. 가입되지 않은 이메일이어도 결과가 같고, 그 메일함에는 코드 대신 가입된 계정이 없다는 안내가 간다
     * (가입 여부는 메일함 주인만 안다)
     */
    void sendResetCode(SendEmailCodeCommand command);

    /** 비밀번호를 바꾸고 그 회원의 모든 기기를 로그아웃한다. 로그인은 하지 않는다 */
    void reset(ResetPasswordCommand command);
}
