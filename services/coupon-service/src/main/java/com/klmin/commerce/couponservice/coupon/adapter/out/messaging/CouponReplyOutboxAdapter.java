package com.klmin.commerce.couponservice.coupon.adapter.out.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.CouponRestored;
import com.klmin.commerce.contract.coupon.CouponUseFailed;
import com.klmin.commerce.contract.coupon.CouponUsed;
import com.klmin.commerce.couponservice.coupon.application.port.out.SendCouponReplyPort;
import com.klmin.commerce.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** 쿠폰 응답을 outbox 에 저장한다. 메시지 키 = orderId */
@Component
class CouponReplyOutboxAdapter implements SendCouponReplyPort {

    private final OutboxWriter outboxWriter;

    CouponReplyOutboxAdapter(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void couponUsed(UUID orderId) {
        outboxWriter.append(Topics.COUPON_REPLY, orderId.toString(), CouponUsed.TYPE, new CouponUsed(orderId));
    }

    @Override
    public void couponUseFailed(UUID orderId, String reason) {
        outboxWriter.append(Topics.COUPON_REPLY, orderId.toString(), CouponUseFailed.TYPE,
                new CouponUseFailed(orderId, reason));
    }

    @Override
    public void couponRestored(UUID orderId) {
        outboxWriter.append(Topics.COUPON_REPLY, orderId.toString(), CouponRestored.TYPE,
                new CouponRestored(orderId));
    }
}
