package com.klmin.commerce.paymentservice.payment.application.port.out;

import com.klmin.commerce.paymentservice.payment.domain.Money;

import java.util.Optional;
import java.util.UUID;

/**
 * 외부 PG. orderId 를 멱등 키로 보내므로 같은 주문으로 다시 요청하면 PG 는 같은 결과를 돌려주고 두 번 승인하지 않는다
 * (실제 PG 의 주문번호 중복 방지와 같은 계약). 응답 직후 죽어 재처리될 때 이중 결제를 막는다.
 */
public interface PaymentGatewayPort {

    /**
     * 승인 요청. paymentKey 는 사용자의 결제 인증 키(ADR 0043). 쓰는지는 PG 마다 다르다(가짜 PG 는 쓰지 않음)
     *
     * @throws com.klmin.commerce.paymentservice.payment.application.PaymentGatewayTimeoutException
     *         제한 시간 안에 응답이 없음. PG 는 계속 처리해 나중에 승인할 수 있다 → {@link #inquire} 로 확정
     */
    GatewayResult approve(UUID orderId, UUID userId, Money amount, String paymentKey);

    /**
     * 거래 조회. PG 가 아직 처리 중이거나 받은 적 없으면 empty.
     * PG 는 orderId 나 paymentKey(승인 때 받은 결제 인증 키, 없으면 null) 중 자기가 쓰는 것으로 찾는다
     */
    Optional<GatewayResult> inquire(UUID orderId, String paymentKey);

    /**
     * 승인된 거래 환불(취소). 같은 주문으로 여러 번 불러도 한 번만 환불된다. 승인 거래가 없으면 아무것도 하지 않는다.
     * transactionId 는 승인 때 PG 가 준 거래 id
     *
     * @param attempt 운영자가 다시 시도한 횟수(처음은 0). PG 가 같은 멱등 키에 처음 응답(거절 포함)을 그대로 돌려줄 수 있어
     *                시도마다 다른 키를 쓴다 (ADR 0045)
     * @throws com.klmin.commerce.paymentservice.payment.application.RefundRejectedException PG 가 영구 거절함.
     *         그 밖의 예외는 일시 오류나 결과 모름이라 같은 시도로 다시 부른다
     */
    void refund(UUID orderId, String transactionId, int attempt);

    /**
     * 승인된 거래의 부분 환불 (ADR 0024). refundId 가 멱등 키라 같은 환불을 여러 번 불러도 한 번만 환불된다
     * (실제 PG 의 부분 취소 요청 번호 중복 방지와 같은 계약).
     * attempt 와 예외는 {@link #refund} 와 같다. 시도가 달라도 이미 된 환불을 또 하지 않아야 한다
     */
    void refundPartially(UUID orderId, String transactionId, UUID refundId, Money amount, int attempt);

    record GatewayResult(boolean approved, String transactionId, String reason) {

        public static GatewayResult approved(String transactionId) {
            return new GatewayResult(true, transactionId, null);
        }

        public static GatewayResult declined(String reason) {
            return new GatewayResult(false, null, reason);
        }
    }
}
