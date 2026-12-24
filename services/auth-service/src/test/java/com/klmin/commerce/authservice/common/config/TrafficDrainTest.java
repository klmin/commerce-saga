package com.klmin.commerce.authservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 종료 대기의 시점과 횟수. 실제 HTTP 응답은 TrafficDrainIntegrationTest 가 확인한다 */
class TrafficDrainTest {

    private static final Duration WAIT = Duration.ofSeconds(2);

    @Test
    void 기다리는_동안_스레드_풀이_새_작업을_받는다() throws Exception {
        var context = context(WAIT);
        var executor = context.getBean(ThreadPoolTaskExecutor.class);
        var ran = new AtomicInteger();

        var closing = CompletableFuture.runAsync(context::close);
        Thread.sleep(WAIT.dividedBy(2));
        executor.submit(ran::incrementAndGet).get();

        assertThat(closing).isNotDone();
        assertThat(ran).hasValue(1);
        closing.join();
        assertThat(executor.getThreadPoolExecutor().isShutdown()).isTrue();
    }

    @Test
    void 기본은_기다리지_않는다() {
        assertThat(closeTime(context(null))).isLessThan(WAIT);
    }

    @Test
    void 자식_컨텍스트가_닫힐_때는_기다리지_않는다() {
        try (var parent = context(WAIT);
                var child = new AnnotationConfigApplicationContext()) {
            child.setParent(parent);
            child.refresh();

            assertThat(closeTime(child)).isLessThan(WAIT);
        }
    }

    private static Duration closeTime(AnnotationConfigApplicationContext context) {
        long start = System.nanoTime();
        context.close();
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private static AnnotationConfigApplicationContext context(Duration wait) {
        var environment = new MockEnvironment();
        if (wait != null) {
            environment.setProperty("shutdown.drain-wait", wait.toMillis() + "ms");
        }
        var context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        // Boot 앱처럼 "2000ms" 를 Duration 으로 바꾼다
        context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
        context.register(TrafficDrain.class);
        context.registerBean(ThreadPoolTaskExecutor.class);
        context.refresh();
        return context;
    }
}
