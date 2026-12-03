package com.klmin.commerce.searchservice.product.application.port.in;

/**
 * 재고 전환을 검색 색인에 반영한다 (ADR 0025). 같은 이벤트가 다시 오거나 옛 이벤트가 늦게 와도 version 으로 걸러지므로
 * 여러 번 불러도 결과가 같다
 */
public interface ApplyStockAvailabilityUseCase {

    /** @return 반영했으면 true. 같은·옛 version 이라 건너뛰었으면 false */
    boolean apply(ApplyStockAvailabilityCommand command);
}
