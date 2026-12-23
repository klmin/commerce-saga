package com.klmin.commerce.paymentservice.payment.application.service;

import com.klmin.commerce.paymentservice.payment.application.RefundRejectedException;
import com.klmin.commerce.paymentservice.payment.application.port.in.PendingRefundResult;
import com.klmin.commerce.paymentservice.payment.application.port.in.ReconcilePartialRefundsUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.in.RefundPaymentPartiallyCommand;
import com.klmin.commerce.paymentservice.payment.application.port.in.RefundPaymentPartiallyUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentGatewayPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentRefundPort;
import com.klmin.commerce.paymentservice.payment.domain.Payment;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 완료된 주문의 부분 환불 (ADR 0024). 요청은 기록하고 바로 응답하며(Saga 는 다음 보상으로), PG 부분 환불은 보정이
 * 끝까지 한다. 결제 취소({@code CancelPayment})가 환불을 결제 서비스 책임으로 두는 것과 같은 방식이다.
 * <p>
 * 보정: PG 호출은 트랜잭션 밖에서 하고, 결과는 환불 행을 잠근 트랜잭션에서 반영한다. PG 부분 환불이 환불 id 로
 * 멱등이라 여러 인스턴스가 같은 환불을 동시에 보정해도 한 번만 환불된다.
 */
@Service
class PartialRefundService implements RefundPaymentPartiallyUseCase, ReconcilePartialRefundsUseCase {

    private final PartialRefundRecorder recorder;
    private final PaymentRefundPort refundPort;
    private final PaymentPort paymentPort;
    private final PaymentGatewayPort gateway;
    private final PaymentReconcileProperties properties;

    PartialRefundService(PartialRefundRecorder recorder, PaymentRefundPort refundPort, PaymentPort paymentPort,
                         PaymentGatewayPort gateway, PaymentReconcileProperties properties) {
        this.recorder = recorder;
        this.refundPort = refundPort;
        this.paymentPort = paymentPort;
        this.gateway = gateway;
        this.properties = properties;
    }

    @Override
    public void refundPartially(UUID messageId, RefundPaymentPartiallyCommand command) {
        recorder.request(messageId, command);
    }

    @Override
    public List<PendingRefundResult> findPendingRefunds() {
        return refundPort.findPending(properties.batchSize());
    }

    @Override
    public void reconcileRefund(UUID refundId) {
        Optional<PaymentRefund> found = refundPort.findById(refundId);
        if (found.isEmpty() || !found.get().isPending()) {
            return;
        }
        PaymentRefund refund = found.get();
        // 부분 환불은 승인된 결제에만 기록된다(Payment.checkPartialRefund). 거래 id 는 그 결제의 것
        String transactionId = paymentPort.findByOrderId(refund.orderId())
                .map(Payment::transactionId)
                .orElseThrow(() -> new IllegalStateException("payment not found for refund: " + refund.id()));
        try {
            gateway.refundPartially(refund.orderId(), transactionId, refund.id(), refund.amount(), refund.retries());
        } catch (RefundRejectedException e) {
            recorder.markRejected(refund.id(), refund.retries(), e.reason());
            return;
        }
        recorder.markRefunded(refund.id());
    }
}
