package com.klmin.commerce.orderservice.review.application.port.in;

/**
 * 알린 평점 합계가 지금 리뷰와 다른 상품을 찾아 알린다 (ADR 0054). 이 기능 전에 쓴 리뷰와, 배포 중 옛 버전이 받은 리뷰가 대상이다.
 * 평소에는 리뷰가 바뀔 때 함께 알리므로 할 일이 없다
 */
public interface ReconcileRatingsUseCase {

    /** @return 이번에 알린 상품 수 */
    int reconcile();
}
