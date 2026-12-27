-- 신규가입 쿠폰 (ADR 0057). 발급 방법: CLAIM = 회원이 쿠폰함에서 받는다, SIGNUP = 발급 기간 안에 가입하면 자동으로 준다.
-- 기본값은 배포 중에 이 열을 모르는 옛 버전이 만드는 쿠폰(모두 CLAIM)을 위한 것이다
alter table coupons add column issue_method varchar(20) not null default 'CLAIM'
    check (issue_method in ('CLAIM', 'SIGNUP'));

-- 발급 시작 = 이 마이그레이션 시각. 토픽을 처음부터 읽어도 그 전에 가입한 회원에게는 주지 않는다
insert into coupons (id, name, discount_amount, min_order_amount, total_quantity, issue_starts_at, issue_ends_at,
                     expires_at, created_at, issue_method)
values ('01900000-0000-7000-8004-000000000001', '신규가입 축하 쿠폰', 3000, 30000, 1000000, now(),
        '2028-01-01T00:00:00+09:00', '2028-02-01T00:00:00+09:00', now(), 'SIGNUP');
