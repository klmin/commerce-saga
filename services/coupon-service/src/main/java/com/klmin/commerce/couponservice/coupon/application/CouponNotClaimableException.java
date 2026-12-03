package com.klmin.commerce.couponservice.coupon.application;

/** 쿠폰을 받을 수 없음 (409). reason 은 응답 본문의 reason 으로 나간다 */
public class CouponNotClaimableException extends RuntimeException {

    public enum Reason {
        /** 수량이 다 나갔다 */
        SOLD_OUT,
        /** 발급 기간이 아니다 (시작 전·끝난 뒤) */
        NOT_ISSUABLE
    }

    private final Reason reason;

    public CouponNotClaimableException(Reason reason) {
        super(reason == Reason.SOLD_OUT ? "쿠폰이 모두 소진되었습니다." : "지금은 받을 수 없는 쿠폰입니다.");
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
