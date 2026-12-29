package com.klmin.commerce.authservice.auth.adapter.in.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.port.in.BootstrapAdminUseCase;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

@ExtendWith(OutputCaptureExtension.class)
class BootstrapAdminSchedulerTest {

    private static final String PASSWORD = "never-log-this-1";

    private final BootstrapAdminUseCase useCase = mock(BootstrapAdminUseCase.class);

    private BootstrapAdminScheduler scheduler(String password) {
        return new BootstrapAdminScheduler(useCase, "admin", password, Duration.ofSeconds(10));
    }

    @Test
    void 비밀번호가_없으면_작업을_걸지_않는다() {
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
        scheduler("").configureTasks(registrar);
        assertThat(registrar.hasTasks()).isFalse();

        scheduler(PASSWORD).configureTasks(registrar);
        assertThat(registrar.getFixedDelayTaskList()).hasSize(1);
    }

    @Test
    void 커넥터가_아직_준비되지_않았으면_될_때까지_다시_하고_만든_뒤에는_멈춘다(CapturedOutput output) {
        when(useCase.createIfAbsent("admin", PASSWORD))
                .thenThrow(new IllegalStateException("slot 없음"))
                .thenReturn(true);
        BootstrapAdminScheduler scheduler = scheduler(PASSWORD);

        scheduler.run();
        scheduler.run();
        scheduler.run();

        verify(useCase, times(2)).createIfAbsent("admin", PASSWORD);
        assertThat(output).contains("최고 관리자 admin 를 만들었다").doesNotContain(PASSWORD);
    }

    @Test
    void 다시_해도_소용없는_실패는_알리고_멈춘다(CapturedOutput output) {
        when(useCase.createIfAbsent("admin", PASSWORD)).thenThrow(new DuplicateLoginIdException());
        BootstrapAdminScheduler taken = scheduler(PASSWORD);
        taken.run();
        taken.run();
        verify(useCase, times(1)).createIfAbsent("admin", PASSWORD);

        when(useCase.createIfAbsent("admin", "short")).thenThrow(new DomainValidationException("비밀번호는 8~64자입니다."));
        BootstrapAdminScheduler invalid = scheduler("short");
        invalid.run();
        invalid.run();
        verify(useCase, times(1)).createIfAbsent("admin", "short");
        assertThat(output).contains("비밀번호는 8~64자입니다.").doesNotContain(PASSWORD);
    }
}
