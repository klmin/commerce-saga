package com.klmin.commerce.authservice.common.config;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 종료할 때 앞단(ALB)이 이 인스턴스를 뺄 때까지 요청을 계속 받는다 (ADR 0046).
 * <p>
 * ALB 는 헬스체크가 두 번 실패해야 대상을 뺀다. 그 전에 포트를 닫으면 그 사이 요청이 502 가 된다. Spring Boot 는 종료를 시작하면서
 * readiness 를 먼저 내리므로(헬스체크 503) 여기서는 기다리기만 한다. 끝나면 graceful shutdown 이 처리 중인 요청을 마친다.
 * <p>
 * 다른 빈이 멈추기 전이어야 요청을 그대로 처리한다. 스레드 풀은 {@link ContextClosedEvent} 를 받으면 바로 새 작업을 거절하므로
 * 그보다 먼저 받는다. 기본은 0(기다리지 않음)이다: EKS 는 {@code preStop} 이 같은 일을 한다
 */
@Component
class TrafficDrain {

    private static final Logger log = LoggerFactory.getLogger(TrafficDrain.class);

    private final ApplicationContext context;
    private final Duration wait;

    TrafficDrain(ApplicationContext context, @Value("${shutdown.drain-wait:0s}") Duration wait) {
        this.context = context;
        this.wait = wait;
    }

    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    void onClosed(ContextClosedEvent event) {
        // 자식 컨텍스트가 닫힐 때의 이벤트도 부모로 올라온다
        if (event.getApplicationContext() != context || !wait.isPositive()) {
            return;
        }
        log.info("종료 전 {}초 동안 요청을 계속 받는다 (readiness 는 내려감)", wait.toSeconds());
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
