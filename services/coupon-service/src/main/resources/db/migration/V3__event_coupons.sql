-- 이벤트 페이지의 예시 쿠폰 (ADR 0058). id·할인액·최소 주문 금액·끝나는 시각은 frontend/apps/web/src/lib/events.ts 와 같다
insert into coupons (id, name, discount_amount, min_order_amount, total_quantity, issue_starts_at, issue_ends_at,
                     expires_at, created_at, issue_method)
values ('01900000-0000-7000-8004-000000000002', '전 회원 감사 쿠폰', 2000, 20000, 1000000, now(),
        '2028-01-01T00:00:00+09:00', '2028-02-01T00:00:00+09:00', now(), 'CLAIM'),
       ('01900000-0000-7000-8004-000000000003', '선착순 100명 쿠폰', 5000, 50000, 100, now(),
        '2028-01-01T00:00:00+09:00', '2028-02-01T00:00:00+09:00', now(), 'CLAIM');
