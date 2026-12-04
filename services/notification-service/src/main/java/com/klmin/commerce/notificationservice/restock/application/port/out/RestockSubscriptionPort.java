package com.klmin.commerce.notificationservice.restock.application.port.out;

import com.klmin.commerce.notificationservice.restock.domain.RestockSubscription;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 재입고 알림 신청 저장 (ADR 0026) */
public interface RestockSubscriptionPort {

    /**
     * 같은 사용자의 신청을 트랜잭션 끝까지 줄 세운다(사용자 단위 락). 서로 다른 상품 신청끼리도 개수 상한 검사와 추가가
     * 겹치지 않게 한다. 상품 행 락보다 먼저 잡는다(알림 처리는 사용자 락을 잡지 않아 교착이 없다)
     */
    void lockUser(UUID userId);

    Optional<RestockSubscription> findActive(UUID userId, UUID productId);

    int countActive(UUID userId);

    void insert(RestockSubscription subscription);

    /** 내 ACTIVE 신청을 CANCELLED 로. @return 바꿨으면 true */
    boolean cancelActive(UUID userId, UUID productId, Instant now);

    /** 상품의 ACTIVE 신청을 모두 NOTIFIED 로 바꾸고 그 신청들을 돌려준다(한 문장, 바뀐 행만) */
    List<RestockSubscription> markActiveNotified(UUID productId, Instant now);

    /** 내 ACTIVE 신청 (최근 신청부터) */
    List<RestockSubscription> findActiveByUser(UUID userId);
}
