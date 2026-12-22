package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 커맨드(order -> payment): 이 주문의 남은 금액(amount)을 결제하라. 같은 주문으로 두 번 결제하지 않는다.
 *
 * @param paymentKey 사용자가 결제창에서 인증한 결제의 키 (ADR 0043). PG 승인에 쓴다. 이 필드 전에 보낸 메시지는 null.
 *                   결제 인증 키는 비밀값이 아니다(승인하려면 결제 서비스의 비밀 키가 따로 필요하다)
 */
public record Pay(UUID orderId, UUID userId, long amount, String paymentKey) {

    public static final String TYPE = "Pay";

    /** 결제 인증 키가 없는 Pay (ADR 0043 이전 계약, 테스트) */
    public Pay(UUID orderId, UUID userId, long amount) {
        this(orderId, userId, amount, null);
    }
}
