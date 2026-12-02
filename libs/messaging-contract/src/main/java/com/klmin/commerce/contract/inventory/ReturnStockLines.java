package com.klmin.commerce.contract.inventory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 커맨드(order -> inventory, 완료된 주문의 부분 취소): 이 주문에서 이 상품들의 줄을 가용 재고로 다시 들여라 (ADR 0024).
 * {@link ReturnStock}(주문 전체)과 달리 줄 단위다. 수량은 예약 기록의 줄 수량을 쓴다(주문 줄 통째로 취소).
 * 같은 취소 건(cancellationId)이 여러 번 와도, 이미 돌려받은 줄이어도 안전하고 항상 {@link StockLinesReturned} 로 응답한다.
 *
 * @param cancellationId 주문의 취소 건 id (UUIDv7). 응답에 그대로 돌려준다
 * @param productIds     돌려받을 줄의 상품 id (비어 있지 않음, 중복 없음)
 */
public record ReturnStockLines(UUID orderId, UUID cancellationId, List<UUID> productIds) {

    public static final String TYPE = "ReturnStockLines";

    // List.copyOf 는 null 요소에서 예외라 역직렬화가 실패한다. 받는 쪽이 값을 검사해 DLT 로 보내도록 null 요소도 그대로 둔다
    public ReturnStockLines {
        productIds = productIds == null ? null : Collections.unmodifiableList(new ArrayList<>(productIds));
    }
}
