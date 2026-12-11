package com.klmin.commerce.authservice.auth.adapter.in.scheduler;

import com.klmin.commerce.authservice.auth.application.port.in.RetryBackChannelLogoutUseCase;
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
 * 전달에 실패한 Back-Channel Logout 을 다시 보낸다 (ADR 0035). 여러 인스턴스가 함께 돌아도 행을 나눠 집는다
 * ({@code FOR UPDATE SKIP LOCKED}). 실패하면 다음 주기에 다시 한다
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "auth.oauth.backchannel-logout.retry", name = "enabled", havingValue = "true",
        matchIfMissing = true)
class BackChannelLogoutRetryScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BackChannelLogoutRetryScheduler.class);

    private final RetryBackChannelLogoutUseCase useCase;
    private final Duration interval;

    BackChannelLogoutRetryScheduler(RetryBackChannelLogoutUseCase useCase,
                                    @Value("${auth.oauth.backchannel-logout.retry.interval:1s}") Duration interval) {
        this.useCase = useCase;
        this.interval = interval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::run, interval);
    }

    void run() {
        try {
            useCase.retryDue();
        } catch (RuntimeException e) {
            log.warn("Back-Channel 로그아웃 다시 보내기 실패, 다음 주기에 다시 시도", e);
        }
    }
}
