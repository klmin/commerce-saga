package com.klmin.commerce.orderservice.order.adapter.in.web;

import java.util.UUID;

/**
 * 부분 취소 접수 응답 (ADR 0024). 결과는 주문 조회의 취소 건 목록·Saga 타임라인으로 본다.
 *
 * @param cancellationId 만든(또는 같은 요청으로 진행 중인) 취소 건
 * @param order          접수 직후의 주문 (취소 건은 REQUESTED)
 */
record PartialCancelResponse(UUID cancellationId, OrderResponse order) {
}
