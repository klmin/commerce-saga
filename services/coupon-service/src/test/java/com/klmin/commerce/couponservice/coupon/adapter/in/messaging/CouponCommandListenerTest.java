package com.klmin.commerce.couponservice.coupon.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.RestoreCoupon;
import com.klmin.commerce.contract.coupon.UseCoupon;
import com.klmin.commerce.couponservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponCommand;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CouponCommandListenerTest {

    final List<UseCouponCommand> used = new ArrayList<>();
    final List<UUID> restored = new ArrayList<>();
    final CouponCommandListener listener = new CouponCommandListener((id, c) -> used.add(c),
            (id, orderId) -> restored.add(orderId), new JsonMapper());

    private static ConsumerRecord<String, String> record(String type, String value, boolean withId) {
        ConsumerRecord<String, String> r = new ConsumerRecord<>(Topics.COUPON_COMMAND, 0, 0, "k", value);
        if (type != null) {
            r.headers().add(new RecordHeader(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8)));
        }
        if (withId) {
            r.headers().add(new RecordHeader(MessageHeaders.ID,
                    UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        }
        return r;
    }

    @Test
    void routesUseAndRestore() {
        UUID order = UUID.randomUUID(), user = UUID.randomUUID(), coupon = UUID.randomUUID();

        listener.onMessage(record(UseCoupon.TYPE, "{\"orderId\":\"" + order + "\",\"userId\":\"" + user
                + "\",\"userCouponId\":\"" + coupon + "\",\"discountAmount\":3000,\"orderAmount\":12000}", true));
        listener.onMessage(record(RestoreCoupon.TYPE, "{\"orderId\":\"" + order + "\"}", true));

        assertThat(used).containsExactly(new UseCouponCommand(order, user, coupon, 3_000, 12_000));
        assertThat(restored).containsExactly(order);
    }

    @Test
    void permanentErrors_areNonRetryable() {
        assertThatThrownBy(() -> listener.onMessage(record(null, "{}", true)))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record("UsePoint", "{}", true)))
                .isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(RestoreCoupon.TYPE, "{}", true)))
                .as("orderId 없음").isInstanceOf(NonRetryableMessageException.class);
        assertThatThrownBy(() -> listener.onMessage(record(RestoreCoupon.TYPE,
                "{\"orderId\":\"" + UUID.randomUUID() + "\"}", false)))
                .as("id 헤더 없음").isInstanceOf(NonRetryableMessageException.class);
    }
}
