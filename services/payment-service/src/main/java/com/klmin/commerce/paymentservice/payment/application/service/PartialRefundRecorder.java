package com.klmin.commerce.paymentservice.payment.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.paymentservice.common.error.DomainValidationException;
import com.klmin.commerce.paymentservice.payment.application.PartialRefundRejectedException;
import com.klmin.commerce.paymentservice.payment.application.port.in.RefundPaymentPartiallyCommand;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentRefundPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PublishRefundEventPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.SendPaymentReplyPort;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import com.klmin.commerce.paymentservice.payment.domain.Payment;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * 부분 환불 기록 + 메시지 처리 기록 + 응답(outbox) 트랜잭션 (ADR 0024). PG 부분 환불은 이 트랜잭션 밖에서 보정이 한다.
 * <ul>
 *   <li>같은 메시지의 재전달: processed_message 로 건너뛴다</li>
 *   <li>같은 취소 건의 다른 메시지(Saga 재전송): 기록된 환불이 있으면 상태를 바꾸지 않고 같은 응답</li>
 *   <li>한 결제에 다른 취소 건이 동시에 와도 결제 행을 잠그고 환불 합을 구하므로 결제 금액을 넘겨 환불하지 않는다</li>
 * </ul>
 */
@Component
class PartialRefundRecorder {

    private static final Logger log = LoggerFactory.getLogger(PartialRefundRecorder.class);

    private final PaymentPort paymentPort;
    private final PaymentRefundPort refundPort;
    private final SendPaymentReplyPort replyPort;
    private final PublishRefundEventPort eventPort;
    private final ProcessedMessagePort processedMessagePort;
    private final Clock clock;

    PartialRefundRecorder(PaymentPort paymentPort, PaymentRefundPort refundPort, SendPaymentReplyPort replyPort,
                          PublishRefundEventPort eventPort, ProcessedMessagePort processedMessagePort, Clock clock) {
        this.paymentPort = paymentPort;
        this.refundPort = refundPort;
        this.replyPort = replyPort;
        this.eventPort = eventPort;
        this.processedMessagePort = processedMessagePort;
        this.clock = clock;
    }

    /**
     * 부분 환불 요청을 기록하고 응답한다. 결제 기록과 맞지 않으면 예외로 트랜잭션 전체(processed_message 포함)를
     * 되돌린다 → 리스너가 DLT 로 보존한다
     */
    @Transactional
    public void request(UUID messageId, RefundPaymentPartiallyCommand command) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("이미 처리한 메시지 건너뜀: RefundPaymentPartially (messageId={}, orderId={})",
                    messageId, command.orderId());
            return;
        }
        Money amount = Money.of(command.amount());
        // 결제 행을 먼저 잠근다. 같은 결제의 다른 취소 건과 줄을 세워 환불 합을 정확히 구한다
        Payment payment = paymentPort.findByOrderIdForUpdate(command.orderId())
                .orElseThrow(() -> new PartialRefundRejectedException(
                        "payment not found for partial refund: orderId=" + command.orderId()));
        Optional<PaymentRefund> existing = refundPort.findByCancellationId(command.cancellationId());
        if (existing.isPresent()) {
            if (!existing.get().matches(command.orderId(), amount)) {
                throw new PartialRefundRejectedException("same cancellation with different order or amount: "
                        + "cancellationId=" + command.cancellationId());
            }
            log.info("같은 취소 건의 부분 환불 재요청, 같은 응답 (orderId={}, cancellationId={})",
                    command.orderId(), command.cancellationId());
            replyPort.paymentPartiallyRefunded(command.orderId(), command.cancellationId());
            return;
        }
        try {
            payment.checkPartialRefund(refundPort.sumAmountByPaymentId(payment.id()), amount);
        } catch (DomainValidationException e) {
            throw new PartialRefundRejectedException(e.getMessage() + " (orderId=" + command.orderId()
                    + ", cancellationId=" + command.cancellationId() + ")");
        }
        refundPort.insert(PaymentRefund.requested(UuidCreator.getTimeOrderedEpoch(), payment.id(), command.orderId(),
                command.cancellationId(), amount, clock.instant()));
        log.info("부분 환불 요청 기록 (orderId={}, cancellationId={}, amount={})",
                command.orderId(), command.cancellationId(), command.amount());
        eventPort.refundStarted(command.orderId(), command.cancellationId(), amount);
        replyPort.paymentPartiallyRefunded(command.orderId(), command.cancellationId());
    }

    /** PG 부분 환불이 끝났다 */
    @Transactional
    public void markRefunded(UUID refundId) {
        refundPort.findByIdForUpdate(refundId).ifPresent(refund -> {
            if (refund.markRefunded(clock.instant())) {
                refundPort.update(refund);
                eventPort.refundCompleted(refund.orderId(), refund.cancellationId(), refund.amount());
                log.info("부분 환불 완료 (orderId={}, cancellationId={}, amount={})",
                        refund.orderId(), refund.cancellationId(), refund.amount().value());
            }
        });
    }

    /** PG 가 부분 환불을 영구 거절했다: 재시도를 멈추고 알린다. attempt 는 거절된 시도 (ADR 0045) */
    @Transactional
    public void markRejected(UUID refundId, int attempt, String reason) {
        refundPort.findByIdForUpdate(refundId).ifPresent(refund -> {
            if (refund.markRejected(attempt, reason, clock.instant())) {
                refundPort.update(refund);
                eventPort.refundFailed(refund.orderId(), refund.cancellationId(), refund.amount(), refund.reason());
                log.error("PG 가 부분 환불을 거절해 재시도를 멈춤, 운영자 확인 필요 (orderId={}, cancellationId={}, reason={})",
                        refund.orderId(), refund.cancellationId(), reason);
            }
        });
    }
}
