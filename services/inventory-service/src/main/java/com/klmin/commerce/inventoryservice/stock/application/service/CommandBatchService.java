package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PersistenceContextPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockReservationPort;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 재고 커맨드 묶음 = 한 트랜잭션 (ADR 0027). 먼저 묶음이 건드릴 재고 행을 productId 순서로 모두 잠가, 여러 인스턴스의 묶음이
 * 서로의 락을 기다리는 교착을 막는다. 그다음 커맨드 사이에 영속성 컨텍스트를 비워 앞 커맨드의 변경(네이티브 UPDATE 포함)을
 * 뒤 커맨드가 DB 에서 다시 읽게 한다. 예외는 삼키지 않는다: 트랜잭션 전체가 롤백되고 리스너가 한 건씩으로 다시 처리한다
 */
@Service
class CommandBatchService implements ProcessCommandBatchUseCase {

    private final StockPort stockPort;
    private final StockReservationPort reservationPort;
    private final PersistenceContextPort persistenceContext;

    CommandBatchService(StockPort stockPort, StockReservationPort reservationPort,
                        PersistenceContextPort persistenceContext) {
        this.stockPort = stockPort;
        this.reservationPort = reservationPort;
        this.persistenceContext = persistenceContext;
    }

    @Override
    @Transactional
    public void processInOneTransaction(Locks locks, List<Runnable> commands) {
        Set<ProductId> products = new HashSet<>();
        locks.productIds().forEach(id -> products.add(ProductId.of(id)));
        products.addAll(reservationPort.productIdsOf(locks.orderIds()));
        stockPort.lockInOrder(products);
        for (Runnable command : commands) {
            command.run();
            persistenceContext.flushAndClear();
        }
    }
}
