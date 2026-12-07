package com.klmin.commerce.orderservice.order.application.port.out;

import java.util.Optional;
import java.util.UUID;

/**
 * 주문 전 쿠폰 확인 (ADR 0030). coupon-service 에 사용자 토큰으로 "이 쿠폰을 이 주문에 쓸 수 있나"를 묻는 조회다.
 * 쿠폰을 지키는 최종 관문은 Saga 의 쿠폰 단계라, 확인할 수 없으면(타임아웃·오류·회로 열림·토큰 없음) 실패가 아니라
 * "확인 못 함"(empty)이고 부르는 쪽은 주문을 받아 Saga 에 맡긴다 (fail-open, ADR 0025 와 같은 모양)
 */
public interface CouponCheckPort {

    /**
     * @param userId 주문하는 사용자 (요청 토큰의 sub 와 같아야 한다. 다르면 확인하지 않는다)
     * @return 확인 결과. 확인할 수 없으면 empty
     */
    Optional<CouponCheck> check(UUID userId, UUID userCouponId, long discountAmount, long orderAmount);

    /**
     * @param reason 쓸 수 없는 이유 (쿠폰 단계의 실패 사유와 같은 값: DISCOUNT_MISMATCH, ALREADY_USED, EXPIRED,
     *               BELOW_MIN_ORDER_AMOUNT, COUPON_NOT_FOUND). 쓸 수 있으면 null
     */
    record CouponCheck(boolean usable, String reason) {
    }
}
