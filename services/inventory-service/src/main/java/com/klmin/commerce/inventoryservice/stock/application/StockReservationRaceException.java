package com.klmin.commerce.inventoryservice.stock.application;

import java.util.UUID;

/**
 * 잠그지 않고 확인했을 때는 재고가 있었는데, 차감(조건부 UPDATE) 때는 다른 예약이 먼저 가져갔다 (매진 직전, ADR 0023).
 * 트랜잭션 전체(멱등 기록·예약 기록·응답 outbox·앞 상품의 차감)를 롤백시키려고 던진다.
 * 재시도할 수 있는 오류다: 리스너 오류 처리가 같은 메시지를 다시 처리하고, 그때는 확인 단계에서 재고 부족으로 거절한다
 */
public class StockReservationRaceException extends RuntimeException {

    public StockReservationRaceException(UUID orderId) {
        super("stock taken by another reservation between check and update: orderId=" + orderId);
    }
}
