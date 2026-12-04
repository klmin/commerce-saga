package com.klmin.commerce.inventoryservice.stock.application.port.out;

import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationLine;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockPort {

    Optional<Stock> findById(ProductId productId);

    /** 잠그지 않고 읽는다(예약 전 확인용, ADR 0023). 없는 상품은 결과에서 빠진다 */
    List<Stock> findAll(Collection<ProductId> productIds);

    /**
     * 예약 수량을 가용에서 예약으로 옮긴다. 상품마다 조건부 UPDATE(가용 >= 수량)를 productId 순서로 보낸다 (ADR 0023).
     * 행 락은 여기서 처음 잡혀 커밋까지 간다. 그래서 같은 트랜잭션의 다른 쓰기(예약 기록 등)는 이보다 먼저 DB 에 나간다.
     * <p>
     * 한 상품이라도 가용이 모자라면 {@code reserved=false} 다. 앞 상품은 이미 차감됐으므로 호출한 쪽이 트랜잭션을 롤백해야 한다.
     * 차감으로 가용이 0 이 된 상품은 같은 UPDATE 에서 availability version 을 올리고 그 전환을 돌려준다 (ADR 0025)
     */
    ReserveResult reserve(List<ReservationLine> lines, Instant now);

    /**
     * 한 번도 알리지 않았는데 가용이 있는 행(availability version 0, available > 0)을 최대 limit 개 잠가(SKIP LOCKED)
     * version 1 로 바꾸고 그 상품들을 돌려준다 (ADR 0025)
     */
    List<ProductId> markInitiallyAnnounced(int limit);

    /**
     * @param reserved 모든 줄을 차감했는가
     * @param soldOut  이 예약으로 품절이 된 상품들 (reserved 일 때만 의미가 있다)
     */
    record ReserveResult(boolean reserved, List<AvailabilityChange> soldOut) {

        public static ReserveResult failed() {
            return new ReserveResult(false, List.of());
        }
    }

    /**
     * 재고 행을 비관적 락(SELECT ... FOR UPDATE)으로 잠가 가져온다. 트랜잭션이 끝날 때까지 다른 예약이 기다린다.
     * 교착을 피하려고 productId 순서로 잠근다. 없는 상품은 결과에서 빠진다.
     */
    List<Stock> findAllForUpdate(Collection<ProductId> productIds);

    /**
     * 재고 행을 productId 순서로 잠그기만 한다(읽은 값은 쓰지 않는다). 커맨드 묶음이 처음에 불러, 묶음 안 커맨드가 어떤 순서로
     * 행을 건드려도 락을 잡는 순서는 늘 productId 순이 되게 한다 (ADR 0027). 없는 상품은 건너뛴다
     */
    void lockInOrder(Collection<ProductId> productIds);

    void update(Collection<Stock> stocks);

    /**
     * 재고 행이 없으면 0 으로 만든다(관리자가 새 상품에 처음 입고할 때, ADR 0019). 이미 있으면 그대로.
     * 동시에 두 트랜잭션이 만들려 해도 하나만 들어간다(뒤는 앞이 끝날 때까지 기다렸다 건너뜀)
     */
    void createIfAbsent(ProductId productId, Instant now);
}
