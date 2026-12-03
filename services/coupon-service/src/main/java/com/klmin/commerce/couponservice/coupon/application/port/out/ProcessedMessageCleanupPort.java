package com.klmin.commerce.couponservice.coupon.application.port.out;

import java.time.Instant;

/** 보존 기간이 지난 processed_message 정리 (ADR 0006) */
public interface ProcessedMessageCleanupPort {

    /**
     * processed_at 이 cutoff 보다 이른 행을 오래된 것부터 최대 limit 개 지운다. 잠긴 행은 건너뛴다
     *
     * @return 지운 행 수
     */
    int deleteProcessedBefore(Instant cutoff, int limit);
}
