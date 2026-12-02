package com.klmin.commerce.pointservice.point.application.service;

import com.klmin.commerce.pointservice.point.application.PartialPointRefundRejectedException;
import com.klmin.commerce.pointservice.point.application.port.in.RefundPointPartiallyCommand;
import com.klmin.commerce.pointservice.point.application.port.out.PointRefundPort;
import com.klmin.commerce.pointservice.point.application.service.PointServiceTest.InMemoryAccounts;
import com.klmin.commerce.pointservice.point.application.service.PointServiceTest.InMemoryUsages;
import com.klmin.commerce.pointservice.point.application.service.PointServiceTest.RecordingReplies;
import com.klmin.commerce.pointservice.point.domain.PointRefund;
import com.klmin.commerce.pointservice.point.domain.PointUsage;
import com.klmin.commerce.pointservice.point.domain.Points;
import com.klmin.commerce.pointservice.point.domain.UserId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.klmin.commerce.pointservice.point.application.service.PointServiceTest.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 포인트 부분 환불: 잔액·기록·응답, 같은 취소 건 재요청, 한도, 사용 기록 없음·통째 환불됨 (ADR 0024) */
class PointPartialRefundServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");

    private final InMemoryAccounts accounts = new InMemoryAccounts();
    private final InMemoryUsages usages = new InMemoryUsages();
    private final InMemoryRefunds refunds = new InMemoryRefunds();
    private final RecordingReplies replies = new RecordingReplies();
    private final InMemoryProcessedMessages processed = new InMemoryProcessedMessages();
    private final PointPartialRefundService service = new PointPartialRefundService(accounts, usages, refunds,
            replies, processed, Clock.fixed(NOW, ZoneOffset.UTC));

    /** user1 이 1,000P 를 써서 잔액이 balance 인 주문 */
    private UUID usedOrder(long balance) {
        accounts.put(1L, balance);
        UUID orderId = UUID.randomUUID();
        usages.insert(PointUsage.used(orderId, UserId.of(uid(1L)), Points.of(1_000L), NOW));
        return orderId;
    }

    @Test
    void refund_addsToBalance_recordsAndReplies() {
        UUID orderId = usedOrder(500);
        UUID cancellationId = UUID.randomUUID();

        service.refundPartially(UUID.randomUUID(), new RefundPointPartiallyCommand(orderId, cancellationId, 300));

        assertThat(accounts.balance(1L)).isEqualTo(800L);
        assertThat(refunds.store).singleElement().satisfies(r -> {
            assertThat(r.cancellationId()).isEqualTo(cancellationId);
            assertThat(r.amount()).isEqualTo(Points.of(300));
            assertThat(r.id().version()).isEqualTo(7);
        });
        assertThat(replies.log).containsExactly("partiallyRefunded:" + orderId + ":" + cancellationId);
    }

    @Test
    void sameMessageSkipped_sameCancellationRepliesAgainWithoutSecondRefund() {
        UUID orderId = usedOrder(500);
        UUID cancellationId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        RefundPointPartiallyCommand command = new RefundPointPartiallyCommand(orderId, cancellationId, 300);

        service.refundPartially(messageId, command);
        service.refundPartially(messageId, command);
        service.refundPartially(UUID.randomUUID(), command);

        assertThat(accounts.balance(1L)).isEqualTo(800L);
        assertThat(refunds.store).hasSize(1);
        assertThat(replies.log).hasSize(2);
    }

    @Test
    void severalCancellations_upToUsedPoints_thenOverLimitIsRejected() {
        UUID orderId = usedOrder(0);
        service.refundPartially(UUID.randomUUID(), new RefundPointPartiallyCommand(orderId, UUID.randomUUID(), 600));
        service.refundPartially(UUID.randomUUID(), new RefundPointPartiallyCommand(orderId, UUID.randomUUID(), 400));

        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPointPartiallyCommand(orderId, UUID.randomUUID(), 1)))
                .isInstanceOf(PartialPointRefundRejectedException.class)
                .hasMessageContaining("exceeds");
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPointPartiallyCommand(orderId, UUID.randomUUID(), Long.MAX_VALUE)))
                .isInstanceOf(PartialPointRefundRejectedException.class);
        assertThat(accounts.balance(1L)).isEqualTo(1_000L);
    }

    @Test
    void sameCancellationWithDifferentPoints_isRejected() {
        UUID orderId = usedOrder(0);
        UUID cancellationId = UUID.randomUUID();
        service.refundPartially(UUID.randomUUID(), new RefundPointPartiallyCommand(orderId, cancellationId, 300));

        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPointPartiallyCommand(orderId, cancellationId, 400)))
                .isInstanceOf(PartialPointRefundRejectedException.class);
    }

    @Test
    void noUsage_orWhollyRefundedUsage_isRejected() {
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPointPartiallyCommand(UUID.randomUUID(), UUID.randomUUID(), 100)))
                .isInstanceOf(PartialPointRefundRejectedException.class);

        UUID orderId = usedOrder(0);
        PointUsage usage = usages.findByOrderId(orderId).orElseThrow();
        usage.refund(NOW);
        usages.update(usage);
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPointPartiallyCommand(orderId, UUID.randomUUID(), 100)))
                .isInstanceOf(PartialPointRefundRejectedException.class);
        assertThat(accounts.balance(1L)).isZero();
    }

    /** point_refunds 인메모리 대역 (cancellation_id 유니크) */
    static class InMemoryRefunds implements PointRefundPort {

        final List<PointRefund> store = new ArrayList<>();

        @Override
        public Optional<PointRefund> findByCancellationId(UUID cancellationId) {
            return store.stream().filter(r -> r.cancellationId().equals(cancellationId)).findFirst();
        }

        @Override
        public Points sumAmountByOrderId(UUID orderId) {
            return Points.of(store.stream().filter(r -> r.orderId().equals(orderId))
                    .mapToLong(r -> r.amount().value()).sum());
        }

        @Override
        public void insert(PointRefund refund) {
            if (findByCancellationId(refund.cancellationId()).isPresent()) {
                throw new IllegalStateException("duplicate cancellation");
            }
            store.add(refund);
        }
    }
}
