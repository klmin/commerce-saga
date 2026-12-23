package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderRefundsUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.OrderRefundResult;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundUseCase;
import com.klmin.commerce.orderservice.order.application.port.out.OrderRefundPort;
import com.klmin.commerce.orderservice.order.application.port.out.ProcessedMessagePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** 환불 읽기 모델 (ADR 0045). 결제 서비스의 사실을 받아 적을 뿐이라 주문 애그리거트·Saga 는 건드리지 않는다 */
@Service
class OrderRefundService implements RecordRefundUseCase, GetOrderRefundsUseCase {

    private static final Logger log = LoggerFactory.getLogger(OrderRefundService.class);

    private final OrderRefundPort refundPort;
    private final ProcessedMessagePort processedMessagePort;
    private final Clock clock;

    OrderRefundService(OrderRefundPort refundPort, ProcessedMessagePort processedMessagePort, Clock clock) {
        this.refundPort = refundPort;
        this.processedMessagePort = processedMessagePort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void record(UUID messageId, RecordRefundCommand command) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("이미 처리한 환불 이벤트 건너뜀: {} (messageId={}, orderId={})", command.status(), messageId,
                    command.orderId());
            return;
        }
        if (refundPort.record(command, clock.instant())) {
            log.info("환불 상태 반영: {} (orderId={}, cancellationId={})", command.status(), command.orderId(),
                    command.cancellationId());
        } else {
            log.info("이미 끝난 환불, 늦은 이벤트 무시: {} (orderId={}, cancellationId={})", command.status(),
                    command.orderId(), command.cancellationId());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderRefundResult> getRefunds(GetOrderQuery query) {
        return refundPort.findByOrder(query.orderId(), query.userId());
    }
}
