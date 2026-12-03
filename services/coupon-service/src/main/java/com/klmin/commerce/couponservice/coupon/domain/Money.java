package com.klmin.commerce.couponservice.coupon.domain;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;

/**
 * 금액(원) 값 객체. 0 이상. 쿠폰 할인액·최소 주문금액·주문 총액에 쓴다.
 * 커맨드·요청으로 들어온 값은 서비스가 먼저 원시 값으로 검사한다. 여기서 던지는 예외는 코드 버그다
 */
public record Money(long value) {

    public Money {
        if (value < 0) {
            throw new DomainValidationException("money must not be negative: " + value);
        }
    }

    public static Money of(long value) {
        return new Money(value);
    }

    public boolean isLessThan(Money other) {
        return value < other.value;
    }
}
