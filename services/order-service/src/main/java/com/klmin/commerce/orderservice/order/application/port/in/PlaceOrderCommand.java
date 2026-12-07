package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

import java.util.List;
import java.util.UUID;

/**
 * @param pointAmount    사용할 포인트 (0 이상 합계 이하). 나머지를 결제한다
 * @param idempotencyKey 클라이언트가 정한 요청 키 (없으면 null). 같은 사용자·같은 키면 주문을 한 번만 만든다
 * @param fromCart       장바구니 주문이면 true. 주문한 상품의 장바구니 줄을 주문과 같은 트랜잭션에서 지운다 (ADR 0016)
 * @param userCouponId   쓸 쿠폰 (없으면 null, ADR 0028)
 * @param couponDiscount 쿠폰 할인액 (쿠폰이 없으면 0). 쿠폰과 함께여야 한다 (도메인이 400)
 */
public record PlaceOrderCommand(UUID userId, List<Line> lines, long pointAmount, String idempotencyKey,
                                boolean fromCart, UUID userCouponId, long couponDiscount) {

    public static final int IDEMPOTENCY_KEY_MAX_LENGTH = 100;

    public PlaceOrderCommand {
        lines = List.copyOf(lines);
        if (idempotencyKey != null && !isValidKey(idempotencyKey)) {
            throw new DomainValidationException("Idempotency-Key must be 1~" + IDEMPOTENCY_KEY_MAX_LENGTH
                    + " visible ASCII characters");
        }
    }

    /** 쿠폰 없는 주문 */
    public PlaceOrderCommand(UUID userId, List<Line> lines, long pointAmount, String idempotencyKey,
                             boolean fromCart) {
        this(userId, lines, pointAmount, idempotencyKey, fromCart, null, 0L);
    }

    public PlaceOrderCommand(UUID userId, List<Line> lines, long pointAmount, String idempotencyKey) {
        this(userId, lines, pointAmount, idempotencyKey, false);
    }

    public PlaceOrderCommand(UUID userId, List<Line> lines, long pointAmount) {
        this(userId, lines, pointAmount, null, false);
    }

    // 공백·제어 문자·비 ASCII 를 막아 로그·DB 에 이상한 값이 남지 않게 한다 (UUID 를 권장)
    private static boolean isValidKey(String key) {
        if (key.isEmpty() || key.length() > IDEMPOTENCY_KEY_MAX_LENGTH) {
            return false;
        }
        return key.chars().allMatch(c -> c >= 0x21 && c <= 0x7E);
    }

    public record Line(UUID productId, int quantity, long unitPrice) {
    }
}
