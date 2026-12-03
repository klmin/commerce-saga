package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.List;

/** 관리자 쿠폰 관리 (ADMIN). 만든 쿠폰은 고치지 않는다 */
public interface ManageCouponsUseCase {

    /** @throws com.klmin.commerce.couponservice.common.error.DomainValidationException 규칙 위반 (400) */
    AdminCouponResult create(CreateCouponCommand command);

    /** 모든 쿠폰 (최근에 만든 순) */
    List<AdminCouponResult> list();
}
