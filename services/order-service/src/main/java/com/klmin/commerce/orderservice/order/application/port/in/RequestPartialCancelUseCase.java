package com.klmin.commerce.orderservice.order.application.port.in;

import java.time.Duration;

public interface RequestPartialCancelUseCase {

    /**
     * 완료된 주문의 줄 단위 취소·반품 (ADR 0024). 취소 건을 만들고 결제 부분 환불 -> 포인트 부분 환불 -> 재고 반환을 시작한다.
     * 진행 중인 취소 건과 상품이 같으면 그 취소 건을 그대로 돌려준다(멱등).
     * 남의 주문이거나 없는 주문이면 404, 상품 목록이 잘못되면 400, 지금 상태로 받을 수 없으면 409
     */
    RequestPartialCancelResult requestPartialCancel(RequestPartialCancelCommand command);

    /** 완료 후 취소·반품을 받는 기간 (설정 {@code order.cancel.return-window}). 조회 응답의 기한 표시용 */
    Duration returnWindow();
}
