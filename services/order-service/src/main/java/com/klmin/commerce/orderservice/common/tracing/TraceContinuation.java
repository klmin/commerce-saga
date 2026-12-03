package com.klmin.commerce.orderservice.common.tracing;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 저장해 둔 trace 문맥(W3C {@code traceparent})을 이어 span 을 하나 열고 그 안에서 일을 한다 (ADR 0022, 0029).
 * <p>
 * 주기 작업(단계 타임아웃 재전송)은 요청이나 메시지 없이 시작해 trace 문맥이 없다. 그대로 두면 그 안에서 넣는 outbox 행에
 * traceparent 가 없어 받는 쪽이 새 trace 를 시작한다. 이 span 이 현재 span 이 되므로 outbox 행·로그가 원래 trace 에 붙는다.
 * span 은 OpenTelemetry API 로 열고 실제로는 Java agent 가 만든다. agent 가 없으면 저장한 문맥만 현재로 두어 traceparent 는
 * 그대로 이어진다. 문맥이 없으면 span 없이 그대로 실행한다.
 */
@Component
public class TraceContinuation {

    private static final W3CTraceContextPropagator W3C = W3CTraceContextPropagator.getInstance();

    private static final TextMapGetter<String> TRACEPARENT = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(String carrier) {
            return List.of("traceparent");
        }

        @Override
        public String get(String carrier, String key) {
            return "traceparent".equals(key) ? carrier : null;
        }
    };

    private final Tracer tracer = GlobalOpenTelemetry.getTracer("commerce-saga");

    /**
     * @param traceparent 이을 trace 문맥. null 이면 span 없이 실행한다
     * @param name        span 이름
     * @param orderId     span 속성 {@code order.id} (주문 id 로 trace 를 찾을 때)
     */
    public void run(String traceparent, String name, UUID orderId, Runnable work) {
        if (traceparent == null) {
            work.run();
            return;
        }
        Context parent = W3C.extract(Context.root(), traceparent, TRACEPARENT);
        Span span = tracer.spanBuilder(name)
                .setParent(parent)
                .setAttribute("order.id", orderId.toString())
                .startSpan();
        try (Scope ignored = parent.with(span).makeCurrent()) {
            work.run();
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            span.end();
        }
    }
}
