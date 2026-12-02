package com.klmin.commerce.inventoryservice.stock.application.port.in;

import java.util.UUID;

public interface ReturnStockLinesUseCase {

    /**
     * 완료된 주문의 부분 취소: 이 상품들의 줄을 가용 재고로 다시 들이고 StockLinesReturned 를 응답한다 (같은 트랜잭션, ADR 0024).
     * 같은 messageId 는 한 번만, 같은 취소 건·이미 돌려받은 줄은 재고를 다시 바꾸지 않고 항상 같은 응답을 보낸다.
     *
     * @throws com.klmin.commerce.inventoryservice.stock.application.StockLinesReturnRejectedException 예약 기록과 맞지 않음
     */
    void returnLines(UUID messageId, ReturnStockLinesCommand command);
}
