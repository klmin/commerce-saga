package com.klmin.commerce.orderservice.order.domain;

import java.util.UUID;

/**
 * Saga 전이 결과로 해야 할 일. 도메인은 무엇을 할지만 정하고, 메시지 발행·주문 상태 반영은 애플리케이션이 한다.
 */
public sealed interface SagaAction {

    record ReserveStock() implements SagaAction {
    }

    record UsePoint(Points amount) implements SagaAction {
    }

    /** 결제 승인 요청. paymentKey 는 사용자가 결제창에서 인증한 결제의 키 (ADR 0043) */
    record Pay(Money amount, String paymentKey) implements SagaAction {
    }

    /** 사용자의 결제 인증을 기다린다 (ADR 0043). 보낼 커맨드는 없다 */
    record AwaitPayment() implements SagaAction {
    }

    record RefundPoint() implements SagaAction {
    }

    /** 쿠폰 사용 (ADR 0028). 쿠폰 id·할인액·주문 총액은 주문에서 읽는다 */
    record UseCoupon() implements SagaAction {
    }

    /** 이 주문에 쓴 쿠폰을 돌려줌 (보상, 완료 후 전체 취소, ADR 0028) */
    record RestoreCoupon() implements SagaAction {
    }

    record ReleaseStock() implements SagaAction {
    }

    /** 완료 후 취소: 팔린 재고를 다시 들인다 (ADR 0020) */
    record ReturnStock() implements SagaAction {
    }

    /** 결제 취소 (결제 결과를 끝내 못 받아 포기). 승인됐으면 결제 서비스가 환불한다 */
    record CancelPayment(Money amount) implements SagaAction {
    }

    /** 주문 완료 처리 + OrderCompleted 이벤트 */
    record Complete() implements SagaAction {
    }

    /**
     * 주문 취소 처리 + OrderCancelled 이벤트. reason 은 처음 실패한 단계의 사유 또는 사용자 취소.
     * afterCompletion 이면 완료됐던 주문을 사용자가 취소했다 (ADR 0020)
     */
    record Cancel(String reason, boolean afterCompletion) implements SagaAction {

        public Cancel(String reason) {
            this(reason, false);
        }
    }

    /** 부분 취소: 취소 건의 현금을 부분 환불 (ADR 0024) */
    record RefundPaymentPartially(UUID cancellationId, Money amount) implements SagaAction {
    }

    /** 부분 취소: 취소 건의 포인트를 돌려줌 (ADR 0024) */
    record RefundPointPartially(UUID cancellationId, Points amount) implements SagaAction {
    }

    /** 부분 취소: 취소 건의 줄을 가용 재고로 다시 들임. 상품 id 는 주문의 줄에서 읽는다 (ADR 0024) */
    record ReturnStockLines(UUID cancellationId) implements SagaAction {
    }

    /**
     * 부분 취소가 끝남: 취소 건 완료 처리 + 이벤트 (ADR 0024).
     * orderCancelled 면 마지막 줄까지 취소돼 주문이 CANCELLED 가 된다 (OrderCancelled 만 낸다), 아니면 OrderPartiallyCancelled
     */
    record FinishPartialCancel(UUID cancellationId, boolean orderCancelled) implements SagaAction {
    }

    /** 현재 단계와 맞지 않는 응답 (중복·늦은 응답). 아무것도 하지 않는다 */
    record Ignore() implements SagaAction {
    }
}
