package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import com.klmin.commerce.inventoryservice.stock.application.port.out.StockPort;
import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationLine;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class StockPersistenceAdapter implements StockPort {

    private final StockJpaRepository repository;

    StockPersistenceAdapter(StockJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Stock> findById(ProductId productId) {
        return repository.findById(productId.value()).map(StockPersistenceAdapter::toDomain);
    }

    @Override
    public List<Stock> findAll(Collection<ProductId> productIds) {
        if (productIds.isEmpty()) {
            return List.of();
        }
        return repository.findAllById(productIds.stream().map(ProductId::value).toList()).stream()
                .map(StockPersistenceAdapter::toDomain).toList();
    }

    // findAllForUpdate 와 같은 productId 순서로 잠가 예약·해제·확정이 서로 교착하지 않게 한다
    @Override
    public ReserveResult reserve(List<ReservationLine> lines, Instant now) {
        List<ReservationLine> ordered = lines.stream()
                .sorted(Comparator.comparing((ReservationLine l) -> l.productId().value(), StockPersistenceAdapter::compareAsPostgres))
                .toList();
        // 앞서 persist 한 예약 기록을 행 락보다 먼저 내보낸다 (락 보유 시간을 줄이려고, ADR 0023)
        repository.flush();
        List<AvailabilityChange> soldOut = new ArrayList<>();
        for (ReservationLine line : ordered) {
            List<Object[]> rows = repository.reserveIfAvailable(line.productId().value(), line.quantity().value(), now);
            if (rows.isEmpty()) {
                return ReserveResult.failed();
            }
            long available = ((Number) rows.getFirst()[0]).longValue();
            long version = ((Number) rows.getFirst()[1]).longValue();
            if (available == 0) {
                soldOut.add(new AvailabilityChange(line.productId(), false, version));
            }
        }
        return new ReserveResult(true, List.copyOf(soldOut));
    }

    @Override
    public List<Stock> findAllForUpdate(Collection<ProductId> productIds) {
        if (productIds.isEmpty()) {
            return List.of();
        }
        return repository.findAllForUpdate(productIds.stream().map(ProductId::value).toList()).stream().map(StockPersistenceAdapter::toDomain).toList();
    }

    @Override
    public void lockInOrder(Collection<ProductId> productIds) {
        if (!productIds.isEmpty()) {
            repository.lockInOrder(productIds.stream().map(ProductId::value).toList());
        }
    }

    // 같은 트랜잭션에서 잠가 조회한 엔티티(1차 캐시)에 값만 옮긴다. 커밋 때 더티 체킹으로 UPDATE
    @Override
    public void update(Collection<Stock> stocks) {
        for (Stock stock : stocks) {
            StockJpaEntity entity = repository.findById(stock.productId().value())
                    .orElseThrow(() -> new IllegalStateException("stock not found: " + stock.productId()));
            entity.change(stock.available(), stock.reserved(), stock.availabilityVersion(), stock.updatedAt());
        }
    }

    @Override
    public List<ProductId> markInitiallyAnnounced(int limit) {
        repository.flush();
        return repository.markInitiallyAnnounced(limit).stream().map(ProductId::of).toList();
    }

    @Override
    public void createIfAbsent(ProductId productId, Instant now) {
        repository.insertIfAbsent(productId.value(), now);
    }

    // Postgres uuid 순서 = 16바이트 부호 없는 비교. UUID.compareTo 는 부호 있는 long 비교라 최상위 비트가 1 이면 순서가 다르다
    static int compareAsPostgres(UUID a, UUID b) {
        int high = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
        return high != 0 ? high : Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
    }

    private static Stock toDomain(StockJpaEntity e) {
        return Stock.restore(ProductId.of(e.getProductId()), e.getAvailable(), e.getReserved(),
                e.getAvailabilityVersion(), e.getUpdatedAt());
    }
}
