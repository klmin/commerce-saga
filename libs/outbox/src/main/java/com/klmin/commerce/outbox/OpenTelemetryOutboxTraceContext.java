package com.klmin.commerce.outbox;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenTelemetry API 로 현재 span 을 W3C {@code traceparent} 로 꺼내고 되살린다 (ADR 0029).
 * <p>
 * 앱은 API 만 쓰고, 실제 span 은 OpenTelemetry Java agent 가 만든다. agent 가 없으면 현재 span 이 없어 null 을 저장한다
 */
class OpenTelemetryOutboxTraceContext implements OutboxTraceContext {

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

    @Override
    public String currentTraceparent() {
        SpanContext span = Span.current().getSpanContext();
        if (!span.isValid()) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        W3C.inject(Context.current(), carrier, Map::put);
        return carrier.get("traceparent");
    }

    @Override
    public void runWithin(String traceparent, Runnable work) {
        if (traceparent == null) {
            work.run();
            return;
        }
        Context stored = W3C.extract(Context.root(), traceparent, TRACEPARENT);
        try (Scope ignored = stored.makeCurrent()) {
            work.run();
        }
    }
}
