package com.klmin.commerce.couponservice.coupon.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.couponservice.coupon.application.CouponNotClaimableException;
import com.klmin.commerce.couponservice.coupon.application.CouponNotFoundException;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponQueryPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 선착순 쿠폰 받기 (ADR 0028 결정 3).
 * <ol>
 *   <li>이미 받은 쿠폰이 있으면 수량·기간과 상관없이 그것을 돌려준다(멱등: 응답을 잃고 다시 보내도 같은 결과)</li>
 *   <li>없으면 발급 수를 조건부 UPDATE 로 늘리고(소진·기간 아님이면 409) 같은 트랜잭션에서 받은 쿠폰을 넣는다</li>
 *   <li>같은 사용자의 동시 요청이 먼저 넣었으면 이 트랜잭션을 롤백하고(발급 수도 되돌아감) 새 트랜잭션에서 그 쿠폰을 읽어 돌려준다</li>
 * </ol>
 */
@Service
class ClaimCouponService implements ClaimCouponUseCase {

    private final CouponPort couponPort;
    private final UserCouponPort userCouponPort;
    private final CouponQueryPort queryPort;
    private final TransactionOperations tx;
    private final Clock clock;

    ClaimCouponService(
            CouponPort couponPort,
            UserCouponPort userCouponPort,
            CouponQueryPort queryPort,
            TransactionOperations tx,
            Clock clock) {
        this.couponPort = couponPort;
        this.userCouponPort = userCouponPort;
        this.queryPort = queryPort;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public ClaimCouponResult claim(UUID userId, UUID couponId) {
        try {
            return tx.execute(status -> claimOnce(userId, couponId));
        } catch (ClaimedConcurrently e) {
            return tx.execute(status -> new ClaimCouponResult(
                    false,
                    queryPort
                            .findMine(userId, couponId)
                            .orElseThrow(() -> new IllegalStateException("claimed coupon disappeared: " + couponId))));
        }
    }

    private ClaimCouponResult claimOnce(UUID userId, UUID couponId) {
        Optional<MyCouponResult> existing = queryPort.findMine(userId, couponId);
        if (existing.isPresent()) {
            return new ClaimCouponResult(false, existing.get());
        }
        // 신규가입 쿠폰은 받기로 받을 수 없다. 있는지도 알리지 않는다 (ADR 0057)
        Coupon coupon = couponPort
                .findById(couponId)
                .filter(Coupon::isClaimable)
                .orElseThrow(() -> new CouponNotFoundException(couponId));
        Instant now = clock.instant();
        if (!couponPort.increaseIssued(couponId, now)) {
            // 같은 사용자의 동시 요청이 마지막 한 장을 받고 커밋했으면 UPDATE 는 그 커밋을 기다린 뒤 수량 조건에서
            // 실패한다. READ COMMITTED 라 다시 읽으면 그 쿠폰이 보이므로 그것을 돌려준다(이미 받은 쿠폰은 200)
            Optional<MyCouponResult> claimedMeanwhile = queryPort.findMine(userId, couponId);
            if (claimedMeanwhile.isPresent()) {
                return new ClaimCouponResult(false, claimedMeanwhile.get());
            }
            throw new CouponNotClaimableException(
                    coupon.isInIssuePeriod(now)
                            ? CouponNotClaimableException.Reason.SOLD_OUT
                            : CouponNotClaimableException.Reason.NOT_ISSUABLE);
        }
        UserCoupon issued = UserCoupon.issue(UuidCreator.getTimeOrderedEpoch(), couponId, UserId.of(userId), now);
        if (!userCouponPort.insertIfAbsent(issued)) {
            throw new ClaimedConcurrently();
        }
        return new ClaimCouponResult(
                true,
                queryPort
                        .findMine(userId, couponId)
                        .orElseThrow(() -> new IllegalStateException("issued coupon not found: " + issued.id())));
    }

    /** 같은 사용자의 동시 요청이 먼저 받았다. 롤백 신호로만 쓴다 */
    private static final class ClaimedConcurrently extends RuntimeException {
        ClaimedConcurrently() {
            super(null, null, false, false);
        }
    }
}
