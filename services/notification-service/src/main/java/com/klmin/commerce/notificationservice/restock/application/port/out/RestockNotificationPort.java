package com.klmin.commerce.notificationservice.restock.application.port.out;

import com.klmin.commerce.notificationservice.restock.domain.RestockSubscription;

/** 재입고 알림을 남긴다 (ADR 0026). 신청 id 로 유니크라 같은 신청에 두 번 남지 않는다 */
public interface RestockNotificationPort {

    /** @return 새로 남겼으면 true, 이미 있으면 false */
    boolean notifyRestock(RestockSubscription subscription);
}
