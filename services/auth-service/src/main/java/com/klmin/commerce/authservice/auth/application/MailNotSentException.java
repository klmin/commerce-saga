package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.TemporarilyUnavailableException;

public class MailNotSentException extends TemporarilyUnavailableException {

    public MailNotSentException(Throwable cause) {
        super("메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.", cause);
    }
}
