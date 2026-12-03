package com.klmin.commerce.contract.inventory;

import java.time.Instant;
import java.util.UUID;

/**
 * 이벤트(inventory.events): 상품의 "살 수 있음 ↔ 품절"이 바뀌었다 (ADR 0025). 메시지 키 = productId (상품 단위 순서).
 * 가용 재고가 0 이 되면 {@code inStock=false}, 0 에서 올라가면 {@code true}. 수량 변화마다 내지 않는다(남은 수량은 싣지 않음).
 * <p>
 * {@code version} 은 상품별로 전환마다 1씩 오르는 값이다(커밋 순서와 같다). 받는 쪽은 가진 값보다 큰 version 만 반영해
 * 늦게 온·중복된 이벤트를 거른다. 같은 version 이 다시 올 수 있다(처음 한 번·다시 보내기 스크립트).
 * 받는 쪽: search(검색 결과의 품절 표시) 등. 발행자는 누가 받는지 모른다.
 */
public record StockAvailabilityChanged(UUID productId, boolean inStock, long version, Instant occurredAt) {

    public static final String TYPE = "StockAvailabilityChanged";
}
