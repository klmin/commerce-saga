package com.klmin.commerce.inventoryservice.stock.application.port.out;

/**
 * 한 트랜잭션에서 여러 커맨드를 처리할 때(ADR 0027) 커맨드 사이에 영속성 컨텍스트를 비운다. 앞 커맨드가 네이티브 UPDATE 로 바꾼
 * 재고를 뒤 커맨드가 옛 엔티티로 보지 않게 한다. 비우기 전에 쓰기를 DB 로 내보낸다
 */
public interface PersistenceContextPort {

    void flushAndClear();
}
