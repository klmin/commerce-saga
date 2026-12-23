package com.klmin.commerce.paymentservice.payment.application.service;

import com.klmin.commerce.paymentservice.payment.application.PaymentNotFoundException;
import com.klmin.commerce.paymentservice.payment.application.port.in.RetryFailedRefundsUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentRefundPort;
import com.klmin.commerce.paymentservice.payment.application.port.out.PublishRefundEventPort;
import com.klmin.commerce.paymentservice.payment.domain.Payment;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
class RefundRetryService implements RetryFailedRefundsUseCase {

    private static final Logger log = LoggerFactory.getLogger(RefundRetryService.class);

    private final PaymentPort paymentPort;
    private final PaymentRefundPort refundPort;
    private final PublishRefundEventPort eventPort;
    private final Clock clock;

    RefundRetryService(PaymentPort paymentPort, PaymentRefundPort refundPort, PublishRefundEventPort eventPort,
                       Clock clock) {
        this.paymentPort = paymentPort;
        this.refundPort = refundPort;
        this.eventPort = eventPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int retryFailedRefunds(UUID orderId) {
        Instant now = clock.instant();
        int retried = 0;
        Payment payment = paymentPort.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new PaymentNotFoundException(orderId));
        if (payment.retryRefund(now)) {
            paymentPort.update(payment);
            eventPort.refundStarted(orderId, null, payment.amount());
            retried++;
        }
        for (PaymentRefund refund : refundPort.findFailedByOrderIdForUpdate(orderId)) {
            if (refund.retry(now)) {
                refundPort.update(refund);
                eventPort.refundStarted(orderId, refund.cancellationId(), refund.amount());
                retried++;
            }
        }
        log.info("실패한 환불 다시 시도 (orderId={}, 환불 수={})", orderId, retried);
        return retried;
    }
}
