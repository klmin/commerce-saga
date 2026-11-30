package com.klmin.commerce.orderservice.common.tracing;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * 저장해 둔 trace 문맥(W3C {@code traceparent})을 이어 span 을 하나 열고 그 안에서 일을 한다 (ADR 0022).
 * <p>
 * 주기 작업(단계 타임아웃 재전송)은 요청이나 메시지 없이 시작해 trace 문맥이 없다. 그대로 두면 그 안에서 넣는 outbox 행에
 * traceparent 가 없어 받는 쪽이 새 trace 를 시작한다. 이 span 이 현재 span 이 되므로 outbox 행·로그가 원래 trace 에 붙는다.
 * 문맥이 없거나 tracing 이 없으면 span 없이 그대로 실행한다.
 */
@Component
public class TraceContinuation {

    private final Tracer tracer;
    private final Propagator propagator;

    @Autowired
    TraceContinuation(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(tracer.getIfAvailable(), propagator.getIfAvailable());
    }

    TraceContinuation(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /**
     * @param traceparent 이을 trace 문맥. null 이면 span 없이 실행한다
     * @param name        span 이름
     * @param orderId     span 태그 {@code order.id} (주문 id 로 trace 를 찾을 때)
     */
    public void run(String traceparent, String name, UUID orderId, Runnable work) {
        if (traceparent == null || tracer == null || propagator == null) {
            work.run();
            return;
        }
        Span span = propagator.extract(Map.of("traceparent", traceparent), Map::get)
                .name(name)
                .tag("order.id", orderId.toString())
                .start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            work.run();
        } catch (RuntimeException e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
