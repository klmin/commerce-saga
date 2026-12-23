-- 환불 읽기 모델 (ADR 0045). 환불의 주인은 payment-service 이고, 여기는 payment.events 로 받은 사본이다.
-- refund_id: 부분 취소·반품이면 취소 건 id, 주문 전체 환불이면 주문 id (키를 하나로 만들려고).
-- orders 를 FK 로 잇지 않는다: 다른 서비스가 낸 사실이라 이 DB 의 행 유무로 받기를 거절하지 않는다
create table order_refunds (
    order_id   uuid        not null,
    refund_id  uuid        not null,
    amount     bigint      not null,
    status     varchar(20) not null,
    -- PG 거절 사유 (FAILED 일 때만). 운영자용이라 API 로 내보내지 않는다
    reason     text,
    updated_at timestamptz not null,
    primary key (order_id, refund_id)
);
