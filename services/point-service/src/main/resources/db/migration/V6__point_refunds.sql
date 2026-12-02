-- 완료된 주문의 부분 취소에 따른 포인트 부분 환불 (ADR 0024). 취소 건(cancellation_id)마다 한 행이라 두 번 돌려주지 않는다.
-- 잔액 증가와 같은 트랜잭션에서 INSERT 한다. id 는 UUIDv7 (생성 순서, 포인트 내역 커서)
create table point_refunds (
    id              uuid        primary key,
    cancellation_id uuid        not null unique,
    order_id        uuid        not null,
    user_id         uuid        not null,
    amount          bigint      not null check (amount > 0),
    created_at      timestamptz not null
);

-- 주문별 부분 환불 합계 (한도 검사)
create index idx_point_refunds_order_id on point_refunds (order_id);
-- 내 포인트 내역(커서 페이징)
create index idx_point_refunds_user_id_id on point_refunds (user_id, id);
