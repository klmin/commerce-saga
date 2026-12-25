-- 매출 장부 (ADR 0049). 관리자 통계는 총·회원별·상품별 모두 이 뷰만 읽어 합계가 서로 맞는다.
-- 줄 하나가 판매(주문 완료)로 한 번, 취소가 끝나면 환불로 한 번 나온다. 환불은 끝난 때의 매출에서 뺀다.
--
-- 주문의 결제 금액·취소 건의 현금 환불을 줄 금액(쿠폰 몫을 뺀 값) 비율로 나눈다. 누적 금액을 내림한 값의 차라
-- 줄 몫의 합이 결제 금액·환불 금액과 정확히 같다.
-- 창의 partition by 에 시각·회원을 함께 적은 것은 그 열의 조건을 창 계산 전에 거르게 하려는 것이다(값은 주문마다 하나)
create view sales_ledger as
select occurred_at, user_id, order_id, product_id,
       quantity as sold, 0 as returned,
       coalesce(floor(cash * running / nullif(whole, 0)) - floor(cash * (running - net) / nullif(whole, 0)), 0)::bigint as paid,
       0::bigint as refunded
from (
    select o.completed_at as occurred_at, o.user_id, o.id as order_id, l.product_id, l.quantity,
           l.unit_price * l.quantity - l.discount_share as net,
           o.total_amount - o.coupon_discount - o.point_amount as cash,
           sum(l.unit_price * l.quantity - l.discount_share)
               over (partition by o.id, o.completed_at, o.user_id order by l.line_no) as running,
           sum(l.unit_price * l.quantity - l.discount_share)
               over (partition by o.id, o.completed_at, o.user_id) as whole
    from orders o
    join order_lines l on l.order_id = o.id
    where o.completed_at is not null
) sale
union all
select occurred_at, user_id, order_id, product_id,
       0, quantity,
       0,
       coalesce(floor(cash * running / nullif(whole, 0)) - floor(cash * (running - net) / nullif(whole, 0)), 0)::bigint
from (
    select c.completed_at as occurred_at, o.user_id, o.id as order_id, l.product_id, l.quantity,
           l.unit_price * l.quantity - l.discount_share as net,
           c.refund_amount as cash,
           sum(l.unit_price * l.quantity - l.discount_share)
               over (partition by c.id, c.completed_at, o.user_id order by l.line_no) as running,
           sum(l.unit_price * l.quantity - l.discount_share)
               over (partition by c.id, c.completed_at, o.user_id) as whole
    from order_cancellations c
    join orders o on o.id = c.order_id
    join order_lines l on l.cancellation_id = c.id
    where c.completed_at is not null and o.completed_at is not null
) refund;

create index idx_orders_completed_at on orders (completed_at) where completed_at is not null;
create index idx_order_cancellations_completed_at on order_cancellations (completed_at) where completed_at is not null;
