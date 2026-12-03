package com.klmin.commerce.inventoryservice.stock.application.port.in;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 재고 커맨드 묶음을 한 트랜잭션에서 차례로 처리한다 (ADR 0027). 커맨드 하나하나는 지금 유스케이스 그대로이고 이 트랜잭션에
 * 합류한다(멱등 기록·예약·outbox·품절 전환이 한 번의 커밋으로 함께 나간다). 커맨드마다 커밋하던 비용(fsync·왕복)을 묶음이 나눠 낸다.
 * <p>
 * 묶음은 건드린 재고 행의 락을 커밋까지 쥔다. 커맨드 순서대로 잠그면 여러 인스턴스의 묶음이 서로 다른 순서로 행을 잡아
 * 교착한다. 그래서 커맨드를 돌리기 전에 묶음이 건드릴 재고 행을 productId 순서로 먼저 모두 잠근다({@link Locks}).
 * <p>
 * 하나라도 예외면 묶음 전체가 롤백되고 예외를 그대로 던진다. 부르는 쪽(리스너)은 같은 묶음을 한 건씩 다시 처리한다
 */
public interface ProcessCommandBatchUseCase {

    void processInOneTransaction(Locks locks, List<Runnable> commands);

    /**
     * 묶음이 건드릴 재고 행. 본문에 상품이 있는 커맨드(예약·줄 반환)는 productIds, 주문만 있는 커맨드(해제·전체 반환)는
     * orderIds(그 주문의 예약 줄 상품을 잠근다). 빠진 상품이 있어도 정합성은 같고(커맨드가 그때 잠근다) 교착 가능성만 남는다
     */
    record Locks(Set<UUID> productIds, Set<UUID> orderIds) {

        public Locks {
            productIds = Set.copyOf(productIds);
            orderIds = Set.copyOf(orderIds);
        }

        public static Locks none() {
            return new Locks(Set.of(), Set.of());
        }
    }
}
