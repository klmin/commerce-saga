package com.klmin.commerce.outbox;

/**
 * outbox 에 메시지를 넣는 시점의 trace 문맥(W3C {@code traceparent})을 저장하고, relay 가 보낼 때 그 문맥을 되살린다.
 * <p>
 * 저장한 값은 relay 가 Kafka 헤더 {@code traceparent} 로 싣는다(스케줄러는 직접, Debezium 은 Outbox Event Router 의
 * additional placement 로). 받는 쪽 리스너 span(OpenTelemetry Java agent)이 이 헤더를 이어받아, 주문 요청부터 Saga 의
 * 마지막 응답까지가 trace 하나로 이어진다 (ADR 0013, 0029).
 */
@FunctionalInterface
public interface OutboxTraceContext {

    /** trace 를 쓰지 않을 때 */
    OutboxTraceContext NONE = () -> null;

    /** @return 현재 span 의 {@code traceparent}, 현재 span 이 없으면 null */
    String currentTraceparent();

    /**
     * 저장해 둔 문맥을 현재 문맥으로 두고 일을 한다 (스케줄러 relay 의 전송).
     * <p>
     * agent 는 Kafka 로 보낼 때 그때의 현재 문맥으로 헤더 {@code traceparent} 를 쓴다. relay 는 요청·메시지 없이 도는 주기
     * 작업이라 그대로 보내면 relay 의 문맥(새 trace)으로 덮인다. 넣은 시점의 문맥을 현재로 두면 보내는 span 도 원래 trace 에
     * 붙고 받는 쪽도 그 trace 를 잇는다.
     *
     * @param traceparent 저장해 둔 문맥. null 이면 그대로 실행한다
     */
    default void runWithin(String traceparent, Runnable work) {
        work.run();
    }
}
