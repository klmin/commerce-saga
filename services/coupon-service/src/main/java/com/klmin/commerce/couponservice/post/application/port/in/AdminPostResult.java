package com.klmin.commerce.couponservice.post.application.port.in;

import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import java.time.Instant;
import java.util.UUID;

public record AdminPostResult(
        UUID id,
        Placement placement,
        String title,
        String description,
        UUID couponId,
        String linkPath,
        BannerTone tone,
        boolean enabled,
        int sortOrder,
        Instant startsAt,
        Instant endsAt) {}
