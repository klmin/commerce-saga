package com.klmin.commerce.pointservice.point.application;

/**
 * 포인트 부분 환불 요청이 사용 기록과 맞지 않는다 (사용 기록 없음·USED 아님·한도 초과, 같은 취소 건인데 주문·포인트가 다름).
 * order 가 정한 값과 기록이 어긋난 데이터 불일치라 다시 처리해도 같다 → 리스너가 DLT 로 보낸다 (ADR 0024)
 */
public class PartialPointRefundRejectedException extends RuntimeException {

    public PartialPointRefundRejectedException(String message) {
        super(message);
    }
}
