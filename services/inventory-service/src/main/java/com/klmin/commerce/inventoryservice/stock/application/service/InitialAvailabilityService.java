package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.stock.application.port.in.AnnounceInitialAvailabilityUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PublishStockEventPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockPort;
import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 처음 한 번 "살 수 있음" 알림 (ADR 0025). version 0 → 1 변경 + outbox = 한 트랜잭션.
 * 행은 FOR UPDATE SKIP LOCKED 로 잠그므로 예약·다른 인스턴스와 겹치지 않는다. 잠근 동안 온 예약은 기다렸다가 version 1 을 보고
 * 다음 전환을 version 2 로 낸다. outbox 를 쓸 수 없으면(Debezium slot 이 아직 없음) 통째로 롤백되고 다음 주기에 다시 한다
 */
@Service
class InitialAvailabilityService implements AnnounceInitialAvailabilityUseCase {

    private final StockPort stockPort;
    private final PublishStockEventPort eventPort;
    private final Clock clock;
    private final int batchSize;

    InitialAvailabilityService(StockPort stockPort, PublishStockEventPort eventPort, Clock clock,
                               @Value("${stock.availability.announce.batch-size:500}") int batchSize) {
        this.stockPort = stockPort;
        this.eventPort = eventPort;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Override
    @Transactional
    public int announceBatch() {
        List<ProductId> announced = stockPort.markInitiallyAnnounced(batchSize);
        Instant now = clock.instant();
        announced.forEach(id -> eventPort.availabilityChanged(new AvailabilityChange(id, true, 1), now));
        return announced.size();
    }
}
