package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.UUID;

public interface CheckPurchaseUseCase {

    /** 완료된 주문으로 산 상품인지. 취소·반품을 신청했거나 끝낸 줄은 빼고 본다 */
    boolean hasPurchased(UUID userId, UUID productId);
}
