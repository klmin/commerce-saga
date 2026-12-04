package com.klmin.commerce.inventoryservice.stock.adapter.in.scheduler;

import com.klmin.commerce.inventoryservice.stock.application.port.in.AnnounceInitialAvailabilityUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;

/**
 * 처음 한 번 "살 수 있음" 알림을 주기적으로 (ADR 0025). 알릴 행이 없으면 빈 UPDATE 한 번이다.
 * 실패하면(Debezium slot 이 아직 없어 outbox 를 쓸 수 없음 등) 다음 주기에 다시 한다
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "stock.availability.announce", name = "enabled", havingValue = "true",
        matchIfMissing = true)
class InitialAvailabilityScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(InitialAvailabilityScheduler.class);

    private final AnnounceInitialAvailabilityUseCase useCase;
    private final Duration interval;

    InitialAvailabilityScheduler(AnnounceInitialAvailabilityUseCase useCase,
                                 @Value("${stock.availability.announce.interval:10s}") Duration interval) {
        this.useCase = useCase;
        this.interval = interval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::run, interval);
    }

    void run() {
        try {
            int announced = useCase.announceBatch();
            if (announced > 0) {
                log.info("재고 \"살 수 있음\" 처음 알림 {}건", announced);
            }
        } catch (RuntimeException e) {
            log.info("재고 처음 알림 실패, 다음 주기에 다시 시도: {}", e.getMessage());
        }
    }
}
