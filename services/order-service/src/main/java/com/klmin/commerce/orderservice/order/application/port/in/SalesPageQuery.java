package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

/** 순매출이 많은 순서의 한 쪽 */
public record SalesPageQuery(Period period, int page, int size) {

    public static final int MAX_SIZE = 100;
    public static final int MAX_PAGE = 10_000;

    public enum Period {
        LAST_30_DAYS,
        ALL
    }

    public SalesPageQuery {
        if (page < 0 || page > MAX_PAGE) {
            throw new DomainValidationException("page must be between 0 and " + MAX_PAGE);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new DomainValidationException("size must be between 1 and " + MAX_SIZE);
        }
    }
}
