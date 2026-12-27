-- 관리자가 올리는 이벤트와 홈 배너 (ADR 0059)
create table posts (
    id          uuid primary key,
    placement   varchar(20)  not null check (placement in ('EVENT', 'HOME_BANNER')),
    title       varchar(60)  not null,
    description varchar(300) not null,
    -- 이벤트에서 줄 쿠폰
    coupon_id   uuid references coupons (id),
    -- 배너를 누르면 갈 화면과 배경색
    link_path   varchar(200),
    tone        varchar(20) check (tone in ('BLUE', 'GREEN', 'DARK')),
    enabled     boolean      not null,
    sort_order  int          not null check (sort_order between 0 and 999),
    starts_at   timestamptz  not null,
    ends_at     timestamptz  not null,
    created_at  timestamptz  not null,
    check (starts_at < ends_at),
    check ((placement = 'EVENT' and link_path is null and tone is null)
        or (placement = 'HOME_BANNER' and coupon_id is null and link_path is not null and tone is not null))
);

-- 예시 이벤트 셋(화면 코드에 있던 것, ADR 0058)과 배너 하나
insert into posts (id, placement, title, description, coupon_id, link_path, tone, enabled, sort_order, starts_at,
                   ends_at, created_at)
values ('01900000-0000-7000-8005-000000000001', 'EVENT', '신규가입 혜택',
        '가입하면 1,000P와 쿠폰 한 장을 바로 드립니다. 따로 신청하지 않아도 됩니다.',
        '01900000-0000-7000-8004-000000000001', null, null, true, 10, now(), '2028-01-01T00:00:00+09:00', now()),
       ('01900000-0000-7000-8005-000000000002', 'EVENT', '전 회원 감사 쿠폰',
        '회원이면 누구나 한 장씩 받을 수 있습니다.',
        '01900000-0000-7000-8004-000000000002', null, null, true, 20, now(), '2028-01-01T00:00:00+09:00', now()),
       ('01900000-0000-7000-8005-000000000003', 'EVENT', '선착순 100명 쿠폰',
        '먼저 받는 100명에게 한 장씩 드립니다. 다 나가면 끝납니다.',
        '01900000-0000-7000-8004-000000000003', null, null, true, 30, now(), '2028-01-01T00:00:00+09:00', now()),
       ('01900000-0000-7000-8005-000000000004', 'HOME_BANNER', '지금 가입하면 3,000원 할인 쿠폰',
        '진행 중인 이벤트와 쿠폰을 한눈에 보세요.',
        null, '/events', 'BLUE', true, 10, now(), '2028-01-01T00:00:00+09:00', now());
