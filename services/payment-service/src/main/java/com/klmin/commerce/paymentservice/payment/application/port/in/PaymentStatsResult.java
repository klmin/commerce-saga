package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.time.Duration;

/**
 * 결제 보정 대상 통계 (메트릭용, ADR 0007·0013).
 *
 * @param unknown            PG 결과를 모르는 결제 수 (PG 타임아웃 후 조회로 확정 전)
 * @param oldestUnknownAge   그중 가장 오래된 것이 UNKNOWN 으로 기록된 뒤(PG 타임아웃) 지난 시간. 없으면 0
 * @param refundPending      PG 환불을 기다리는 환불 수 (취소 요청을 받은 승인 결제 + 부분 환불)
 * @param oldestRefundPendingAge 그중 가장 오래된 것이 취소 요청을 받은 뒤 지난 시간. 없으면 0
 * @param refundFailed       PG 가 거절해 멈춘 환불 수 (결제 전체 + 부분, ADR 0045)
 */
public record PaymentStatsResult(long unknown, Duration oldestUnknownAge, long refundPending,
                                 Duration oldestRefundPendingAge, long refundFailed) {
}
