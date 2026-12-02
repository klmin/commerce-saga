package com.klmin.commerce.pointservice.point.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.pointservice.common.error.DomainValidationException;
import com.klmin.commerce.pointservice.common.error.InvariantViolationException;
import com.klmin.commerce.pointservice.point.application.PartialPointRefundRejectedException;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointPartiallyCommand;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointPartiallyUseCase;
import com.klmin.commerce.pointservice.point.application.port.out.PointAccountPort;
import com.klmin.commerce.pointservice.point.application.port.out.PointRefundPort;
import com.klmin.commerce.pointservice.point.application.port.out.PointUsagePort;
import com.klmin.commerce.pointservice.point.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.pointservice.point.application.port.out.SendPointReplyPort;
import com.klmin.commerce.pointservice.point.domain.PointAccount;
import com.klmin.commerce.pointservice.point.domain.PointRefund;
import com.klmin.commerce.pointservice.point.domain.PointUsage;
import com.klmin.commerce.pointservice.point.domain.Points;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 완료된 주문의 포인트 부분 환불 (ADR 0024). 잔액 증가 + 환불 기록 + 응답 outbox 를 한 트랜잭션에서 한다.
 * <ul>
 *   <li>같은 메시지의 재전달: processed_message 로 건너뛴다</li>
 *   <li>같은 취소 건의 다른 메시지(Saga 재전송): 기록이 있으면 잔액을 바꾸지 않고 같은 응답</li>
 *   <li>한 주문에 다른 취소 건이 동시에 와도 계정 행을 잠근 뒤 환불 합을 구하므로 사용한 포인트를 넘겨 돌려주지 않는다</li>
 * </ul>
 * 사용 기록과 맞지 않으면 예외로 트랜잭션 전체(processed_message 포함)를 되돌린다 → 리스너가 DLT 로 보존한다.
 */
@Service
class PointPartialRefundService implements RefundPointPartiallyUseCase {

    private static final Logger log = LoggerFactory.getLogger(PointPartialRefundService.class);

    private final PointAccountPort accountPort;
    private final PointUsagePort usagePort;
    private final PointRefundPort refundPort;
    private final SendPointReplyPort replyPort;
    private final ProcessedMessagePort processedMessagePort;
    private final Clock clock;

    PointPartialRefundService(PointAccountPort accountPort, PointUsagePort usagePort, PointRefundPort refundPort,
                              SendPointReplyPort replyPort, ProcessedMessagePort processedMessagePort, Clock clock) {
        this.accountPort = accountPort;
        this.usagePort = usagePort;
        this.refundPort = refundPort;
        this.replyPort = replyPort;
        this.processedMessagePort = processedMessagePort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void refundPartially(UUID messageId, RefundPointPartiallyCommand command) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("이미 처리한 메시지 건너뜀: RefundPointPartially (messageId={}, orderId={})",
                    messageId, command.orderId());
            return;
        }
        Points amount = Points.of(command.amount());
        PointUsage usage = usagePort.findByOrderId(command.orderId())
                .filter(u -> u.userId() != null)
                .orElseThrow(() -> reject("point usage not found", command));
        // 계정 행을 먼저 잠근다. 같은 사용자의 차감·환불, 같은 주문의 다른 취소 건과 줄을 세워 환불 합을 정확히 구한다
        PointAccount account = accountPort.findByIdForUpdate(usage.userId())
                .orElseThrow(() -> new InvariantViolationException("point account disappeared: userId="
                        + usage.userId().value() + ", orderId=" + command.orderId()));
        Optional<PointRefund> existing = refundPort.findByCancellationId(command.cancellationId());
        if (existing.isPresent()) {
            if (!existing.get().matches(command.orderId(), amount)) {
                throw reject("same cancellation with different order or points", command);
            }
            log.info("같은 취소 건의 포인트 부분 환불 재요청, 같은 응답 (orderId={}, cancellationId={})",
                    command.orderId(), command.cancellationId());
            replyPort.pointPartiallyRefunded(command.orderId(), command.cancellationId());
            return;
        }
        try {
            usage.checkPartialRefund(refundPort.sumAmountByOrderId(command.orderId()), amount);
        } catch (DomainValidationException e) {
            throw reject(e.getMessage(), command);
        }
        Instant now = clock.instant();
        account.refund(amount, now);
        accountPort.update(account);
        refundPort.insert(new PointRefund(UuidCreator.getTimeOrderedEpoch(), command.cancellationId(),
                command.orderId(), usage.userId(), amount, now));
        log.info("포인트 부분 환불 (orderId={}, cancellationId={}, points={})",
                command.orderId(), command.cancellationId(), command.amount());
        replyPort.pointPartiallyRefunded(command.orderId(), command.cancellationId());
    }

    private static PartialPointRefundRejectedException reject(String reason, RefundPointPartiallyCommand command) {
        return new PartialPointRefundRejectedException(reason + " (orderId=" + command.orderId()
                + ", cancellationId=" + command.cancellationId() + ")");
    }
}
