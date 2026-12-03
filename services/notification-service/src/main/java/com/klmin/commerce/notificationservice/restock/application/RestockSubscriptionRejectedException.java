package com.klmin.commerce.notificationservice.restock.application;

/** 재입고 알림 신청을 받을 수 없음 (409, ADR 0026) */
public class RestockSubscriptionRejectedException extends RuntimeException {

    public enum Reason { ALREADY_IN_STOCK, TOO_MANY }

    private final Reason reason;

    public RestockSubscriptionRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
