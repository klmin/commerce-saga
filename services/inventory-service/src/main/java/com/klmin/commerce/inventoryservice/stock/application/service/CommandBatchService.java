package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PersistenceContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 재고 커맨드 묶음 = 한 트랜잭션 (ADR 0027). 커맨드 사이에 영속성 컨텍스트를 비워 앞 커맨드의 변경(네이티브 UPDATE 포함)을
 * 뒤 커맨드가 DB 에서 다시 읽게 한다. 예외는 삼키지 않는다: 트랜잭션 전체가 롤백되고 리스너가 한 건씩으로 다시 처리한다
 */
@Service
class CommandBatchService implements ProcessCommandBatchUseCase {

    private final PersistenceContextPort persistenceContext;

    CommandBatchService(PersistenceContextPort persistenceContext) {
        this.persistenceContext = persistenceContext;
    }

    @Override
    @Transactional
    public void processInOneTransaction(List<Runnable> commands) {
        for (Runnable command : commands) {
            command.run();
            persistenceContext.flushAndClear();
        }
    }
}
