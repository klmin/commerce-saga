package com.klmin.commerce.inventoryservice.stock.application.port.in;

import java.util.List;

/**
 * 재고 커맨드 묶음을 한 트랜잭션에서 차례로 처리한다 (ADR 0027). 커맨드 하나하나는 지금 유스케이스 그대로이고 이 트랜잭션에
 * 합류한다(멱등 기록·예약·outbox·품절 전환이 한 번의 커밋으로 함께 나간다). 커맨드마다 커밋하던 비용(fsync·왕복)을 묶음이 나눠 낸다.
 * <p>
 * 하나라도 예외면 묶음 전체가 롤백되고 예외를 그대로 던진다. 부르는 쪽(리스너)은 같은 묶음을 한 건씩 다시 처리한다
 */
public interface ProcessCommandBatchUseCase {

    void processInOneTransaction(List<Runnable> commands);
}
