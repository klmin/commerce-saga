package com.klmin.commerce.notificationservice.restock.application.port.out;

import com.klmin.commerce.notificationservice.restock.domain.ProductAvailability;

import java.time.Instant;
import java.util.UUID;

/** 상품별 "살 수 있음" 읽기 모델 (ADR 0026) */
public interface ProductAvailabilityPort {

    /**
     * 상품 행을 잠가(SELECT … FOR UPDATE) 가져온다. 없으면 품절·version 0 으로 만든 뒤 잠근다.
     * 신청과 알림 처리가 이 락으로 줄 선다. 트랜잭션 안에서 불러야 한다
     */
    ProductAvailability lockOrCreate(UUID productId, Instant now);

    void save(ProductAvailability availability, Instant now);
}
