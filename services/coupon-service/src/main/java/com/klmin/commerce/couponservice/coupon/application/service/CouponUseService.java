package com.klmin.commerce.couponservice.coupon.application.service;

import com.klmin.commerce.couponservice.common.error.InvariantViolationException;
import com.klmin.commerce.couponservice.coupon.application.port.in.RestoreCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponUsagePort;
import com.klmin.commerce.couponservice.coupon.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.couponservice.coupon.application.port.out.SendCouponReplyPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.CouponUsage;
import com.klmin.commerce.couponservice.coupon.domain.CouponUsageStatus;
import com.klmin.commerce.couponservice.coupon.domain.Money;
import com.klmin.commerce.couponservice.coupon.domain.UseRejection;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 주문 Saga 의 쿠폰 사용·복원 (ADR 0028). 받은 쿠폰, 주문별 사용 기록, 응답 outbox 를 한 트랜잭션에서 바꾼다.
 * 같은 메시지의 재전달은 processed_message, 같은 주문의 재요청은 사용 기록(order_id PK)이 거른다 (ADR 0006)
 */
@Service
class CouponUseService implements UseCouponUseCase, RestoreCouponUseCase {

    private static final Logger log = LoggerFactory.getLogger(CouponUseService.class);

    private final CouponPort couponPort;
    private final UserCouponPort userCouponPort;
    private final CouponUsagePort usagePort;
    private final SendCouponReplyPort replyPort;
    private final ProcessedMessagePort processedMessagePort;
    private final Clock clock;

    CouponUseService(CouponPort couponPort, UserCouponPort userCouponPort, CouponUsagePort usagePort,
                     SendCouponReplyPort replyPort, ProcessedMessagePort processedMessagePort, Clock clock) {
        this.couponPort = couponPort;
        this.userCouponPort = userCouponPort;
        this.usagePort = usagePort;
        this.replyPort = replyPort;
        this.processedMessagePort = processedMessagePort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void use(UUID messageId, UseCouponCommand command) {
        if (alreadyProcessed(messageId, "UseCoupon", command.orderId())) {
            return;
        }
        Optional<CouponUsage> existing = usagePort.findByOrderId(command.orderId());
        if (existing.isPresent()) {
            log.info("중복 쿠폰 사용 커맨드, 이전 결과 재응답 (orderId={}, status={})",
                    command.orderId(), existing.get().status());
            replyToUse(existing.get());
            return;
        }

        Instant now = clock.instant();
        // 잘못된 커맨드·쓸 수 없는 쿠폰은 재시도해도 같으므로 예외 대신 실패로 응답한다. 값 객체로 바꾸기 전에 원시 값으로 검사
        if (command.userId() == null || command.userCouponId() == null) {
            reject(command, "invalid command: userId or userCouponId missing", now);
            return;
        }
        if (command.discountAmount() <= 0 || command.orderAmount() < 0) {
            reject(command, "invalid command: discountAmount must be positive and orderAmount not negative", now);
            return;
        }
        Optional<UserCoupon> found = userCouponPort.findById(command.userCouponId());
        if (found.isEmpty()) {
            reject(command, UseRejection.COUPON_NOT_FOUND.name(), now);
            return;
        }
        UserCoupon userCoupon = found.get();
        Coupon coupon = couponPort.findById(userCoupon.couponId())
                .orElseThrow(() -> new InvariantViolationException("coupon definition disappeared: couponId="
                        + userCoupon.couponId() + ", orderId=" + command.orderId()));
        UserId userId = UserId.of(command.userId());
        Optional<UseRejection> rejection = userCoupon.checkUsable(coupon, userId,
                Money.of(command.discountAmount()), Money.of(command.orderAmount()), now);
        if (rejection.isPresent()) {
            reject(command, rejection.get().name(), now);
            return;
        }
        // 검사 뒤 다른 주문이 먼저 썼으면 조건부 UPDATE 가 0건 (같은 쿠폰 동시 사용)
        if (!userCouponPort.markUsed(userCoupon.id(), command.orderId(), now)) {
            reject(command, UseRejection.ALREADY_USED.name(), now);
            return;
        }
        CouponUsage usage = CouponUsage.used(command.orderId(), userCoupon.id(), userId, now);
        usagePort.insert(usage);
        replyToUse(usage);
    }

    @Override
    @Transactional
    public void restore(UUID messageId, UUID orderId) {
        if (alreadyProcessed(messageId, "RestoreCoupon", orderId)) {
            return;
        }
        Instant now = clock.instant();
        Optional<CouponUsage> found = usagePort.findByOrderId(orderId);
        if (found.isEmpty()) {
            // 사용 전에 복원이 온 경우: 돌려줄 것은 없지만 기록을 남겨 늦게 온 UseCoupon 이 쓰지 못하게 한다
            log.warn("사용 기록 없는 쿠폰 복원 요청 (orderId={})", orderId);
            usagePort.insert(CouponUsage.restoredWithoutUsage(orderId, now));
        } else {
            CouponUsage usage = found.get();
            if (usage.markRestored(now)) {
                if (!userCouponPort.markRestored(usage.userCouponId(), orderId)) {
                    throw new InvariantViolationException("used coupon is not held by the order: userCouponId="
                            + usage.userCouponId() + ", orderId=" + orderId);
                }
                usagePort.update(usage);
            } else {
                log.info("돌려줄 쿠폰 없음: 사용 상태 {} (orderId={})", usage.status(), orderId);
            }
        }
        // 보상은 결과가 하나뿐이다. 돌려줬든 돌려줄 게 없었든 오케스트레이터가 다음 단계로 가도록 항상 응답한다
        replyPort.couponRestored(orderId);
    }

    // 같은 메시지의 재전달은 아무것도 바꾸지 않고 응답도 다시 보내지 않는다.
    // 내용이 같은 다른 메시지(오케스트레이터의 재요청)는 ID 가 달라 여기를 지나고 주문별 기록으로 걸러진다
    private boolean alreadyProcessed(UUID messageId, String type, UUID orderId) {
        if (processedMessagePort.markProcessed(messageId)) {
            return false;
        }
        log.info("이미 처리한 메시지 건너뜀: {} (messageId={}, orderId={})", type, messageId, orderId);
        return true;
    }

    private void reject(UseCouponCommand command, String reason, Instant now) {
        CouponUsage usage = CouponUsage.rejected(command.orderId(), command.userCouponId(), command.userId(), reason,
                now);
        usagePort.insert(usage);
        replyToUse(usage);
    }

    // UseCoupon 에 대한 응답. RESTORED 는 이미 보상이 끝난 주문이라 실패로 응답한다 (오케스트레이터는 늦은 응답을 무시)
    private void replyToUse(CouponUsage usage) {
        if (usage.status() == CouponUsageStatus.USED) {
            replyPort.couponUsed(usage.orderId());
        } else if (usage.status() == CouponUsageStatus.RESTORED) {
            replyPort.couponUseFailed(usage.orderId(), "coupon usage already restored");
        } else {
            replyPort.couponUseFailed(usage.orderId(), usage.reason());
        }
    }
}
