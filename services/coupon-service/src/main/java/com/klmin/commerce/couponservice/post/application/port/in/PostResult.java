package com.klmin.commerce.couponservice.post.application.port.in;

import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import java.time.Instant;
import java.util.UUID;

/** 사용자 화면에 보일 게시물. 누구나 읽으므로 회원마다 다른 것(받았는지)은 싣지 않는다 */
public record PostResult(
        UUID id,
        Placement placement,
        String title,
        String description,
        String linkPath,
        BannerTone tone,
        Instant startsAt,
        Instant endsAt,
        Coupon coupon) {

    /** @param signup 가입하면 자동으로 주는 쿠폰인지. 아니면 회원이 받는다 */
    public record Coupon(UUID id, long discountAmount, long minOrderAmount, int remainingQuantity, boolean signup) {}
}
