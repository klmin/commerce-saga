package com.klmin.commerce.inventoryservice.stock.application;

/**
 * 부분 취소의 재고 반환 요청이 예약 기록과 맞지 않는다 (예약 기록 없음, 예약에 없는 상품).
 * order 의 취소 건과 기록이 어긋난 데이터 불일치라 다시 처리해도 같다 → 리스너가 DLT 로 보낸다 (ADR 0024)
 */
public class StockLinesReturnRejectedException extends RuntimeException {

    public StockLinesReturnRejectedException(String message) {
        super(message);
    }
}
