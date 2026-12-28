package com.klmin.commerce.contract.sales;

import java.time.Instant;
import java.util.UUID;

/**
 * 이벤트(sales.events): 상품의 최근 판매 수량이 바뀌었다 (ADR 0064). 메시지 키 = productId (상품 단위 순서).
 * 바뀐 만큼이 아니라 바뀐 뒤의 수량이라, 받는 쪽은 마지막 것만 있으면 된다.
 * <p>
 * {@code version} 은 상품별로 수량이 바뀔 때마다 1씩 오른다(커밋 순서와 같다). 받는 쪽은 가진 값보다 큰 version 만 반영해
 * 늦게 온·중복된 이벤트를 거른다. 같은 version 이 다시 올 수 있다(다시 보내기 스크립트).
 *
 * @param quantity 최근 기간에 완료된 주문의 수량. 취소·반품이 끝난 것은 뺀다. 기간이 지나 모두 빠지면 0
 */
public record ProductSalesChanged(UUID productId, long quantity, long version, Instant occurredAt) {

    public static final String TYPE = "ProductSalesChanged";
}
