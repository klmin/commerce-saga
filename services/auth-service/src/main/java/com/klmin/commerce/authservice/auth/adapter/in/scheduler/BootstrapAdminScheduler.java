package com.klmin.commerce.authservice.auth.adapter.in.scheduler;

import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.port.in.BootstrapAdminUseCase;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * 설정에 비밀번호가 있으면 첫 최고 관리자를 만든다 (ADR 0066). 비밀번호가 없으면 아무 일도 하지 않는다.
 * 시작할 때 한 번이 아니라 될 때까지 다시 한다: 새 환경에서는 가입 이벤트를 보낼 Debezium 커넥터가 서비스보다 늦게 준비되고,
 * 그 전에는 outbox 가 쓰기를 거절한다 (ADR 0004)
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class BootstrapAdminScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminScheduler.class);

    private final BootstrapAdminUseCase useCase;
    private final String loginId;
    private final String password;
    private final Duration retryInterval;
    private volatile boolean finished;

    BootstrapAdminScheduler(
            BootstrapAdminUseCase useCase,
            @Value("${auth.bootstrap-admin.login-id}") String loginId,
            @Value("${auth.bootstrap-admin.password}") String password,
            @Value("${auth.bootstrap-admin.retry-interval}") Duration retryInterval) {
        this.useCase = useCase;
        this.loginId = loginId;
        this.password = password;
        this.retryInterval = retryInterval;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (!password.isBlank()) {
            registrar.addFixedDelayTask(this::run, retryInterval);
        }
    }

    void run() {
        if (finished) {
            return;
        }
        try {
            if (useCase.createIfAbsent(loginId, password)) {
                log.info("최고 관리자 {} 를 만들었다", loginId);
            }
            finished = true;
        } catch (DuplicateLoginIdException e) {
            log.warn("아이디 {} 가 이미 있어 최고 관리자를 만들지 않았다(다른 인스턴스가 방금 만들었으면 정상)", loginId);
            finished = true;
        } catch (DomainValidationException e) {
            // 메시지는 규칙 설명뿐이고 비밀번호는 들어 있지 않다
            log.error("최고 관리자를 만들 수 없는 설정: {}", e.getMessage());
            finished = true;
        } catch (RuntimeException e) {
            log.warn("최고 관리자를 아직 만들지 못했다. {} 뒤에 다시 시도: {}", retryInterval, e.toString());
        }
    }
}
