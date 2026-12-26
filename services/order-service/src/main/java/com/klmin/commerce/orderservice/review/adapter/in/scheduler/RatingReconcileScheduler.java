package com.klmin.commerce.orderservice.review.adapter.in.scheduler;

import com.klmin.commerce.orderservice.review.application.port.in.ReconcileRatingsUseCase;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** 평점 합계 맞추기를 주기적으로 (ADR 0054). 실패하면(Debezium slot 이 아직 없음 등) 다음 주기에 다시 한다 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        prefix = "review.rating.reconcile",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
class RatingReconcileScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(RatingReconcileScheduler.class);

    private final ReconcileRatingsUseCase useCase;
    private final Duration interval;

    RatingReconcileScheduler(
            ReconcileRatingsUseCase useCase, @Value("${review.rating.reconcile.interval:1m}") Duration interval) {
        this.useCase = useCase;
        this.interval = interval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::run, interval);
    }

    void run() {
        try {
            int announced = useCase.reconcile();
            if (announced > 0) {
                log.info("평점 합계를 맞춰 알림 {}건", announced);
            }
        } catch (RuntimeException e) {
            log.warn("평점 합계 맞추기 실패, 다음 주기에 다시 시도: {}", e.getMessage());
        }
    }
}
