-- 쿠폰 정의 (ADR 0028). 관리자가 만들고 고치지 않는다(발급된 쿠폰의 의미가 바뀌지 않게).
-- 선착순 받기는 issued_quantity 를 조건부 UPDATE 로 늘린다 (수량·발급 기간을 UPDATE 가 행 락 안에서 다시 본다)
create table coupons (
    id               uuid primary key,
    name             varchar(100) not null,
    discount_amount  bigint       not null check (discount_amount > 0),
    min_order_amount bigint       not null check (min_order_amount >= 0),
    total_quantity   integer      not null check (total_quantity > 0),
    issued_quantity  integer      not null default 0 check (issued_quantity >= 0),
    issue_starts_at  timestamptz  not null,
    issue_ends_at    timestamptz  not null,
    expires_at       timestamptz  not null,
    created_at       timestamptz  not null,
    check (issued_quantity <= total_quantity),
    check (issue_starts_at < issue_ends_at and issue_ends_at <= expires_at)
);

create index idx_coupons_issue_ends_at on coupons (issue_ends_at);

-- 사용자가 받은 쿠폰. 사람마다 쿠폰 하나에 한 장 (coupon_id, user_id) 유니크.
-- 사용은 status = 'ISSUED' 조건부 UPDATE 로 바꿔 같은 쿠폰을 두 주문이 동시에 쓰지 못한다
create table user_coupons (
    id            uuid primary key,
    coupon_id     uuid        not null references coupons (id),
    user_id       uuid        not null,
    status        varchar(20) not null,
    used_order_id uuid,
    issued_at     timestamptz not null,
    used_at       timestamptz,
    unique (coupon_id, user_id)
);

create index idx_user_coupons_user_id on user_coupons (user_id, id);

-- 주문별 쿠폰 사용 기록. 같은 주문의 커맨드가 다시 와도 이 행으로 판단해 처음 결과를 다시 응답한다 (ADR 0006)
create table coupon_usages (
    order_id       uuid primary key,
    user_coupon_id uuid,                -- 사용 전에 복원 요청이 온 기록은 쿠폰을 모른다
    user_id        uuid,
    status         varchar(20)  not null,
    reason         varchar(200),
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        bigint       not null
);

-- Transactional Outbox (Debezium Outbox Event Router 호환). relay 가 발행 후 삭제한다
create table outbox (
    id            uuid primary key,
    aggregatetype varchar(100) not null,
    aggregateid   varchar(100) not null,
    type          varchar(100) not null,
    payload       jsonb        not null,
    traceparent   varchar(55),
    created_at    timestamptz  not null default now()
);

create index idx_outbox_created_at on outbox (created_at);

-- 멱등 컨슈머: 처리한 메시지 ID (Kafka 헤더 id = 보낸 쪽 outbox.id) (ADR 0006)
create table processed_message (
    message_id   uuid        primary key,
    processed_at timestamptz not null
);

create index idx_processed_message_processed_at on processed_message (processed_at);
