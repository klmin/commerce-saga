-- 쿠폰 사용 단계 (ADR 0028)

-- 주문에 쓴 쿠폰과 할인액. 쿠폰이 없으면 null·0. 결제 금액 = 총액 - 할인 - 포인트
alter table orders add column user_coupon_id uuid;
alter table orders add column coupon_discount bigint not null default 0;
alter table orders add constraint ck_orders_coupon
    check ((user_coupon_id is null and coupon_discount = 0) or (user_coupon_id is not null and coupon_discount > 0));

-- 줄마다 나눈 할인 몫 (줄 금액 비율, 최대 나머지 방식). 부분 취소는 (줄 금액 - 몫) 만큼 돌려준다
alter table order_lines add column discount_share bigint not null default 0;

-- Saga: 할인액이 있으면 쿠폰 사용 단계를 지난다. coupon_used 는 쿠폰 사용 응답을 받았다(보상 때 돌려준다)
alter table order_sagas add column coupon_discount bigint not null default 0;
alter table order_sagas add column coupon_used boolean not null default false;
