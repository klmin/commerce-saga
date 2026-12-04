package com.klmin.commerce.couponservice.coupon.adapter.in.web;

import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CreateCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.ManageCouponsUseCase;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** 관리자 쿠폰 API (ADMIN, Gateway {@code /api/admin/coupons/**}, ADR 0028). 만든 쿠폰은 고치지 않는다 */
@RestController
@RequestMapping("/admin/coupons")
class AdminCouponController {

    private final ManageCouponsUseCase useCase;

    AdminCouponController(ManageCouponsUseCase useCase) {
        this.useCase = useCase;
    }

    /** 만들기. 규칙(할인액 > 0, 수량 1~1,000,000, 발급 시작 < 발급 끝 <= 만료 등) 위반은 400 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AdminCouponResult create(@RequestBody @Validated CreateCouponRequest request) {
        return useCase.create(new CreateCouponCommand(request.name(), request.discountAmount(),
                request.minOrderAmount(), request.totalQuantity(), request.issueStartsAt(), request.issueEndsAt(),
                request.expiresAt()));
    }

    /** 모든 쿠폰과 발급·사용 수 */
    @GetMapping
    List<AdminCouponResult> list() {
        return useCase.list();
    }

    /** @param issueStartsAt 없으면 지금부터 */
    record CreateCouponRequest(@NotBlank String name, @NotNull Long discountAmount, @NotNull Long minOrderAmount,
                               @NotNull Integer totalQuantity, Instant issueStartsAt, @NotNull Instant issueEndsAt,
                               @NotNull Instant expiresAt) {
    }
}
