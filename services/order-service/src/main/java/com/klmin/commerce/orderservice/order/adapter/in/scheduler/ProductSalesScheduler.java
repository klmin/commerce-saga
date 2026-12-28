package com.klmin.commerce.orderservice.order.adapter.in.scheduler;

import com.klmin.commerce.orderservice.order.application.port.in.AnnounceProductSalesUseCase;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** 바뀐 판매 수량을 주기적으로 알린다 (ADR 0064). 실패하면(Debezium slot 이 아직 없음 등) 다음 주기에 다시 한다 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "order.product-sales", name = "enabled", havingValue = "true", matchIfMissing = true)
class ProductSalesScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ProductSalesScheduler.class);

    private final AnnounceProductSalesUseCase useCase;
    private final Duration interval;

    ProductSalesScheduler(
            AnnounceProductSalesUseCase useCase, @Value("${order.product-sales.interval:5m}") Duration interval) {
        this.useCase = useCase;
        this.interval = interval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::run, interval);
    }

    void run() {
        try {
            int announced = useCase.announce();
            if (announced > 0) {
                log.info("상품 판매 수량 알림 {}건", announced);
            }
        } catch (RuntimeException e) {
            log.warn("상품 판매 수량 알림 실패, 다음 주기에 다시 시도: {}", e.getMessage());
        }
    }
}
