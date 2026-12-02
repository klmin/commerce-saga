package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 완료된 주문의 줄 단위 취소·반품 (ADR 0024). userId 는 토큰의 sub: 본인 주문만 취소할 수 있다.
 * 상품 목록의 규칙(비지 않음·중복 없음·주문에 있음)은 도메인이 검사한다 (400).
 *
 * @param reason 사용자가 적은 사유 (선택)
 */
public record RequestPartialCancelCommand(UUID orderId, UUID userId, List<UUID> productIds, String reason) {

    public RequestPartialCancelCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(userId, "userId");
        productIds = productIds == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(productIds));
    }
}
