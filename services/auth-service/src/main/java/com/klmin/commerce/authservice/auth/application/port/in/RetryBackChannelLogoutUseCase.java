package com.klmin.commerce.authservice.auth.application.port.in;

/** 전달에 실패한 Back-Channel Logout 을 다시 보낸다 (ADR 0035) */
public interface RetryBackChannelLogoutUseCase {

    /** 다시 보낼 때가 된 알림을 보낸다 @return 집어 든 알림 수 */
    int retryDue();
}
