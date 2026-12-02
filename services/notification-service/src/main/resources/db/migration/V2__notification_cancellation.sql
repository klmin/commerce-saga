-- 부분 취소 알림 (ADR 0024). 한 주문에 부분 취소가 여러 번 있을 수 있어 취소 건마다 알림 하나.
-- 유니크를 (order_id, type) 에서 (order_id, type, cancellation_id) 로 넓힌다. 취소 건이 없는 알림(완료·취소)은
-- cancellation_id 가 null 이고, NULLS NOT DISTINCT 라 지금처럼 주문·종류마다 하나다
alter table notifications add column cancellation_id uuid;

alter table notifications drop constraint notifications_order_id_type_key;

create unique index uq_notifications_order_type_cancellation
    on notifications (order_id, type, cancellation_id) nulls not distinct;
