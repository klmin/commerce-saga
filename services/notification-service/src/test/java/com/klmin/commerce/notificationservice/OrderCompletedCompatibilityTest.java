package com.klmin.commerce.notificationservice;

import com.klmin.commerce.contract.order.OrderCompleted;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** OrderCompleted.couponDiscount 는 추가한 필드다(ADR 0028). 필드가 없는 옛 메시지도 읽혀야 한다 (ADR 0005) */
class OrderCompletedCompatibilityTest {

    private static final UUID ORDER = UUID.fromString("01900000-0000-7000-8002-000000000001");
    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");

    private final JsonMapper json = new JsonMapper();

    @Test
    void oldMessageWithoutField_readsAsNoDiscount() {
        OrderCompleted event = json.readValue("{\"orderId\":\"" + ORDER + "\",\"userId\":\"" + USER
                + "\",\"totalAmount\":10000,\"pointAmount\":1000,\"paidAmount\":9000}", OrderCompleted.class);

        assertThat(event).isEqualTo(new OrderCompleted(ORDER, USER, 10000, 1000, 9000, 0L));
    }

    @Test
    void newMessage_roundTrips() {
        OrderCompleted event = new OrderCompleted(ORDER, USER, 10000, 1000, 6000, 3000L);

        assertThat(json.readValue(json.writeValueAsString(event), OrderCompleted.class)).isEqualTo(event);
    }
}
