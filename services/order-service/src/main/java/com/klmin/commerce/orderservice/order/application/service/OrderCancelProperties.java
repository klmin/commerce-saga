package com.klmin.commerce.orderservice.order.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 주문 취소 설정 (ADR 0024).
 *
 * @param returnWindow 완료 후 취소·반품(부분·전체)을 받는 기간. 완료 시각부터 센다. 청약철회 기간에 맞춘 7일이 기본값
 */
@ConfigurationProperties("order.cancel")
public record OrderCancelProperties(@DefaultValue("7d") Duration returnWindow) {

    public OrderCancelProperties {
        if (returnWindow == null || returnWindow.isNegative()) {
            throw new IllegalArgumentException("order.cancel.return-window must not be negative");
        }
    }
}
