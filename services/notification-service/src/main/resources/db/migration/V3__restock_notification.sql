-- 재입고 알림 (ADR 0026).

-- 상품별 "살 수 있음" 읽기 모델. inventory.events(StockAvailabilityChanged)의 version 이 이보다 클 때만 반영한다(멱등·순서).
-- 신청과 알림 처리가 같은 상품 행을 FOR UPDATE 로 잠가 줄 선다. 이벤트를 아직 받지 않은 상품은 신청할 때 품절(version 0)로 만든다
create table product_availability (
    product_id uuid        primary key,
    in_stock   boolean     not null,
    version    bigint      not null,
    updated_at timestamptz not null
);

-- 재입고 알림 신청. 사용자·상품마다 ACTIVE 는 하나. 알림을 보내면 NOTIFIED, 사용자가 취소하면 CANCELLED (한 번 알림)
create table restock_subscriptions (
    id           uuid        primary key,
    user_id      uuid        not null,
    product_id   uuid        not null,
    status       varchar(20) not null,
    created_at   timestamptz not null,
    notified_at  timestamptz,
    cancelled_at timestamptz
);

create unique index uq_restock_subscriptions_active
    on restock_subscriptions (user_id, product_id) where status = 'ACTIVE';
create index idx_restock_subscriptions_product_active
    on restock_subscriptions (product_id) where status = 'ACTIVE';
create index idx_restock_subscriptions_user_active
    on restock_subscriptions (user_id, id desc) where status = 'ACTIVE';

-- 알림: 재입고 알림은 주문이 없다. 상품·신청을 남기고 신청마다 하나
alter table notifications alter column order_id drop not null;
alter table notifications add column product_id uuid;
alter table notifications add column subscription_id uuid;

-- 주문 알림의 유니크는 주문이 있는 행에만. 그대로 두면 NULLS NOT DISTINCT 라 주문 없는 재입고 알림끼리 충돌한다
drop index uq_notifications_order_type_cancellation;
create unique index uq_notifications_order_type_cancellation
    on notifications (order_id, type, cancellation_id) nulls not distinct where order_id is not null;
create unique index uq_notifications_subscription
    on notifications (subscription_id) where subscription_id is not null;
