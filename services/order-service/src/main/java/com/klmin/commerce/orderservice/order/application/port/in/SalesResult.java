package com.klmin.commerce.orderservice.order.application.port.in;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 매출 통계 (ADR 0049). 금액은 쿠폰·포인트를 뺀 결제 금액이고, 환불은 취소가 끝난 날로 센다.
 *
 * @param orders   완료된 주문 수
 * @param paid     결제 금액
 * @param refunded 환불 금액
 */
public record SalesResult(long orders, long paid, long refunded) {

    public static final SalesResult NONE = new SalesResult(0, 0, 0);

    /** @param days 최근 30일, 오래된 날부터. 마지막이 오늘(한국 시간) */
    public record Overview(SalesResult total, List<Day> days) {}

    /** @param buyers 그날 주문을 완료한 회원 수. 여러 번 사도 한 명 */
    public record Day(LocalDate date, long buyers, SalesResult sales) {

        public static Day none(LocalDate date) {
            return new Day(date, 0, NONE);
        }
    }

    /** @param lastOrderedAt 기간 안의 마지막 주문 완료 시각 (환불만 있으면 null) */
    public record Customer(UUID userId, SalesResult sales, Instant lastOrderedAt) {}

    /** 상품 하나의 판매. returned 는 취소·반품한 수량 */
    public record Product(UUID productId, long sold, long returned, long paid, long refunded) {}

    public record ProductDay(LocalDate date, long sold, long returned, long paid, long refunded) {

        public static ProductDay none(LocalDate date) {
            return new ProductDay(date, 0, 0, 0, 0);
        }
    }

    public record Buyer(UUID userId, long sold, long returned, long paid, long refunded, Instant lastOrderedAt) {}

    public record Page<T>(List<T> items, boolean hasNext) {}
}
