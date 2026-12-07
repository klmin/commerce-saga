package com.klmin.commerce.couponservice.coupon.adapter.in.web;

import com.klmin.commerce.couponservice.common.web.CurrentUserId;
import com.klmin.commerce.couponservice.coupon.application.CouponNotClaimableException;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CheckCouponUsabilityUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimableCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponQueryUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponUsabilityResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 사용자 쿠폰 API (Gateway {@code /api/coupons/**}, ADR 0028). 사용자는 토큰 {@code sub} 로만 정한다.
 * 받은 쿠폰은 그 사용자의 것만 보인다
 */
@RestController
@RequestMapping("/coupons")
class CouponController {

    private final ClaimCouponUseCase claimUseCase;
    private final CouponQueryUseCase queryUseCase;
    private final CheckCouponUsabilityUseCase usabilityUseCase;

    CouponController(ClaimCouponUseCase claimUseCase, CouponQueryUseCase queryUseCase,
                     CheckCouponUsabilityUseCase usabilityUseCase) {
        this.claimUseCase = claimUseCase;
        this.queryUseCase = queryUseCase;
        this.usabilityUseCase = usabilityUseCase;
    }

    /** 지금 받을 수 있는 쿠폰(발급 기간 안)과 남은 수량, 내가 받았는지 */
    @GetMapping
    List<ClaimableCouponResult> claimable(@CurrentUserId UUID userId) {
        return queryUseCase.claimable(userId);
    }

    /** 받기. 처음이면 201, 이미 받았으면 200(같은 쿠폰), 소진·기간 아님 409, 없는 쿠폰 404 */
    @PostMapping("/{couponId}/claim")
    ResponseEntity<MyCouponResult> claim(@CurrentUserId UUID userId, @PathVariable UUID couponId) {
        ClaimCouponResult result = claimUseCase.claim(userId, couponId);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.coupon());
    }

    /** 내가 받은 쿠폰 */
    @GetMapping("/mine")
    List<MyCouponResult> mine(@CurrentUserId UUID userId) {
        return queryUseCase.mine(userId);
    }

    /**
     * 받은 쿠폰을 이 주문에 쓸 수 있는지 (ADR 0030). order-service 가 주문을 받기 전에 사용자 토큰으로 부른다.
     * 늘 200 이고 쓸 수 없으면 {@code usable=false} 와 이유(쿠폰 단계의 실패 사유와 같은 값). 남의 쿠폰은 COUPON_NOT_FOUND
     */
    @GetMapping("/mine/{userCouponId}/usability")
    CouponUsabilityResult usability(@CurrentUserId UUID userId, @PathVariable UUID userCouponId,
                                    @RequestParam long discountAmount, @RequestParam long orderAmount) {
        return usabilityUseCase.check(userId, userCouponId, discountAmount, orderAmount);
    }

    @ExceptionHandler(CouponNotClaimableException.class)
    ProblemDetail notClaimable(CouponNotClaimableException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("reason", e.reason() == CouponNotClaimableException.Reason.SOLD_OUT
                ? "soldOut" : "notIssuable");
        return body;
    }
}
