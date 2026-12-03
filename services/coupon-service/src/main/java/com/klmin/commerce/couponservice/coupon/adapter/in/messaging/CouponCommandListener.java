package com.klmin.commerce.couponservice.coupon.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.RestoreCoupon;
import com.klmin.commerce.contract.coupon.UseCoupon;
import com.klmin.commerce.couponservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.couponservice.coupon.application.port.in.RestoreCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * coupon.command 소비 (UseCoupon, RestoreCoupon, ADR 0028). 처리 중 일시 오류는 복구될 때까지 재시도하고,
 * 재시도해도 같은 오류(본문·헤더 이상, 모르는 타입)는 DLT 에 보존된다 (KafkaErrorHandlingConfig).
 * 같은 메시지의 재전달은 processed_message(id 헤더)로, 내용이 같은 다른 메시지는 주문별 사용 기록(coupon_usages)으로
 * 걸러져 쿠폰을 두 번 쓰거나 돌려주지 않는다 (ADR 0006)
 */
@Component
class CouponCommandListener {

    private final UseCouponUseCase useCouponUseCase;
    private final RestoreCouponUseCase restoreCouponUseCase;
    private final JsonMapper json;

    CouponCommandListener(UseCouponUseCase useCouponUseCase, RestoreCouponUseCase restoreCouponUseCase,
                          JsonMapper json) {
        this.useCouponUseCase = useCouponUseCase;
        this.restoreCouponUseCase = restoreCouponUseCase;
        this.json = json;
    }

    @KafkaListener(topics = Topics.COUPON_COMMAND)
    void onMessage(ConsumerRecord<String, String> record) {
        // 커맨드 토픽에는 계약에 정한 타입만 온다. 헤더가 없거나 모르는 타입이면 DLT 로 보존한다
        String type = Messages.type(record);
        switch (type) {
            case UseCoupon.TYPE -> {
                UseCoupon command = Messages.read(json, record, UseCoupon.class);
                useCouponUseCase.use(Messages.messageId(record), new UseCouponCommand(
                        Messages.requireOrderId(command.orderId(), record), command.userId(), command.userCouponId(),
                        command.discountAmount(), command.orderAmount()));
            }
            case RestoreCoupon.TYPE -> {
                RestoreCoupon command = Messages.read(json, record, RestoreCoupon.class);
                restoreCouponUseCase.restore(Messages.messageId(record),
                        Messages.requireOrderId(command.orderId(), record));
            }
            case null -> throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
            default -> throw new NonRetryableMessageException(
                    "unknown type " + type + ": " + Messages.describe(record));
        }
    }
}
