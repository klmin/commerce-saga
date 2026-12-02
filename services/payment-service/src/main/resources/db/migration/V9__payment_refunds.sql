-- 완료된 주문의 부분 취소에 따른 부분 환불 (ADR 0024). 취소 건(cancellation_id)마다 한 행이라 같은 취소 건을 두 번 환불하지 않는다.
-- REQUESTED 로 기록하고 바로 응답한 뒤, 결제 보정 스케줄러가 PG 부분 환불을 하고 REFUNDED 로 바꾼다
create table payment_refunds (
    id              uuid primary key,
    payment_id      uuid         not null references payments (id),
    order_id        uuid         not null,
    cancellation_id uuid         not null unique,
    amount          bigint       not null check (amount > 0),
    status          varchar(20)  not null,
    created_at      timestamptz  not null,
    updated_at      timestamptz  not null,
    -- 환불을 요청한 처리의 trace 문맥. 보정이 이어 받는다 (ADR 0022)
    traceparent     varchar(55)
);

-- 결제별 환불 합계 (환불 한도 검사)
create index idx_payment_refunds_payment_id on payment_refunds (payment_id);
-- 보정 대상 (PG 환불 전)
create index idx_payment_refunds_pending on payment_refunds (updated_at) where status = 'REQUESTED';

-- 가짜 PG 쪽 부분 환불 원장. 환불 id 가 멱등 키라 같은 환불을 두 번 하지 않는다 (fake_pg_transactions 처럼 따로 커밋)
create table fake_pg_refunds (
    refund_id  uuid primary key,
    order_id   uuid         not null,
    amount     bigint       not null,
    created_at timestamptz  not null default now()
);
