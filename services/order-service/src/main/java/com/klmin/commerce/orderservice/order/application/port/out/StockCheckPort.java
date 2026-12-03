package com.klmin.commerce.orderservice.order.application.port.out;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 주문 전 재고 확인 (ADR 0025). 상태를 바꾸지 않는 조회이고, 재고를 지키는 최종 관문은 Saga 의 재고 예약이다.
 * 그래서 확인할 수 없으면(타임아웃·오류·회로 열림) 실패가 아니라 "확인 못 함"(empty)이고, 부르는 쪽은 주문을 받아 Saga 에 맡긴다
 * (fail-open). 막으면 inventory 장애가 새 주문 장애로 번진다(ADR 0000)
 */
public interface StockCheckPort {

    /** @return 상품별 지금 가용 재고(재고 행이 없으면 0). 확인할 수 없으면 empty */
    Optional<Map<UUID, Long>> availableQuantities(Collection<UUID> productIds);
}
