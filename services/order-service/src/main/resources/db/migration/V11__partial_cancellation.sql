-- 부분 취소·반품 (ADR 0024)

-- 완료 시각. 완료 후 취소·반품 기한(order.cancel.return-window)을 여기서부터 센다.
-- 이미 완료된 주문은 마지막으로 바뀐 시각으로 채운다. 이미 완료 후 취소된 주문은 기한과 관계없어 비워 둔다
alter table orders add column completed_at timestamptz;
update orders set completed_at = updated_at where status = 'COMPLETED';

-- 취소 건: 완료된 주문의 줄 단위 취소 요청 하나. id 는 앱이 만든 UUIDv7 (메시지에 실린다, ADR 0018).
-- 환불 금액은 요청 때 정해 저장하고 커맨드에 그대로 싣는다 (현금 먼저, 남으면 포인트). 상태는 REQUESTED -> COMPLETED
create table order_cancellations (
    id            uuid primary key,
    order_id      uuid        not null references orders (id),
    status        varchar(20) not null,
    refund_amount bigint      not null,
    refund_point  bigint      not null,
    reason        varchar(200),
    created_at    timestamptz not null,
    completed_at  timestamptz
);

create index idx_order_cancellations_order_id on order_cancellations (order_id);

-- 어느 취소 건으로 취소된 줄인지 (취소 전이면 null). 취소 건과 줄을 한 트랜잭션에 넣으므로 FK 는 커밋 때 검사한다
alter table order_lines add column cancellation_id uuid
    references order_cancellations (id) deferrable initially deferred;

-- Saga 가 지금 처리 중인 취소 건. 응답의 취소 건 id 가 다르면 늦게 온 앞 취소의 응답이라 무시한다.
-- 금액은 타임아웃 재전송 때 같은 커맨드를 다시 만들려고 둔다. cancels_rest 면 끝날 때 주문 전체가 취소된다
alter table order_sagas add column current_cancellation_id uuid;
alter table order_sagas add column current_refund_amount bigint;
alter table order_sagas add column current_refund_point bigint;
alter table order_sagas add column current_cancels_rest boolean not null default false;
