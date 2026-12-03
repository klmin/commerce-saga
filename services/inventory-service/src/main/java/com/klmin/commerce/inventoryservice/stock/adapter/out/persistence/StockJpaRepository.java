package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface StockJpaRepository extends JpaRepository<StockJpaEntity, UUID> {

    // SELECT ... FOR UPDATE. productId 순서(uuid 는 바이트 순이라 어느 트랜잭션이든 같은 순서)로 잠가서 두 주문이 서로의 락을 기다리는 교착을 피한다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockJpaEntity s where s.productId in :productIds order by s.productId")
    List<StockJpaEntity> findAllForUpdate(@Param("productIds") Collection<UUID> productIds);

    // 잠그기만 한다 (커맨드 묶음 시작, ADR 0027). 엔티티를 올리지 않으려고 id 만 돌려받는다. 순서는 findAllForUpdate 와 같다
    @Query(value = "select product_id from stocks where product_id in (:productIds) order by product_id for update",
            nativeQuery = true)
    List<UUID> lockInOrder(@Param("productIds") Collection<UUID> productIds);

    // 예약 차감 (ADR 0023). 행 락은 이 UPDATE 에서 잡힌다. 앞서 persist 한 예약 기록이 락 밖에서 나가도록 부르는 쪽이 먼저 flush 한다.
    // 다른 트랜잭션이 같은 행을 바꾸고 있으면 기다렸다가, 커밋된 새 값으로 조건을 다시 본다(READ COMMITTED) → 모자라면 0행.
    // 이 차감으로 가용이 0 이 되면(SET 의 available 은 바뀌기 전 값) availability_version 을 같은 UPDATE 에서 올린다 (ADR 0025).
    // RETURNING 으로 바뀐 뒤 [available, availability_version] 을 받는다. 결과 행이 있어야 해서 @Modifying 이 아니다
    @Query(value = """
            update stocks set available = available - :quantity, reserved = reserved + :quantity, updated_at = :now,
                availability_version = availability_version + case when available = :quantity then 1 else 0 end
            where product_id = :productId and available >= :quantity
            returning available, availability_version
            """, nativeQuery = true)
    List<Object[]> reserveIfAvailable(@Param("productId") UUID productId, @Param("quantity") long quantity,
                                      @Param("now") Instant now);

    // 처음 한 번 "살 수 있음" 알림 (ADR 0025). 예약·다른 인스턴스가 잡은 행은 건너뛴다(다음 주기에 다시)
    @Query(value = """
            update stocks set availability_version = 1
            where product_id in (
                select product_id from stocks where availability_version = 0 and available > 0
                order by product_id limit :limit for update skip locked)
            returning product_id
            """, nativeQuery = true)
    List<UUID> markInitiallyAnnounced(@Param("limit") int limit);

    // 없을 때만 0 으로. 동시에 같은 행을 넣으면 뒤 INSERT 는 앞 트랜잭션이 끝날 때까지 기다렸다가 건너뛴다
    @Modifying
    @Query(value = """
            insert into stocks (product_id, available, reserved, updated_at) values (:productId, 0, 0, :now)
            on conflict (product_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("productId") UUID productId, @Param("now") Instant now);
}
