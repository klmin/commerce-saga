-- PG 가 영구 거절한 환불 (ADR 0045): payments.status = REFUND_FAILED, payment_refunds.status = FAILED 로 멈추고
-- 운영자가 다시 시도하면 대기(APPROVED + cancel_requested, REQUESTED)로 돌아간다

-- 다시 시도한 횟수. PG 멱등 키를 시도마다 다르게 한다
alter table payments add column refund_retries integer not null default 0;
alter table payment_refunds add column retries integer not null default 0;
alter table payment_refunds add column reason varchar(200);

-- 실패한 환불 수(경보)와 주문별 재시도 조회
create index idx_payments_refund_failed on payments (order_id) where status = 'REFUND_FAILED';
create index idx_payment_refunds_failed on payment_refunds (order_id) where status = 'FAILED';
