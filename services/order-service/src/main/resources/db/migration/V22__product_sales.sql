-- 마지막으로 알린 상품별 최근 판매 수량 (ADR 0064). 행은 앱이 만든다: 이미 있는 주문도 배포 뒤 처음 셀 때 알린다
create table product_sales (
    product_id uuid   primary key,
    -- 최근 기간에 완료된 주문의 수량(취소·반품이 끝난 것은 뺀다)
    quantity   bigint not null default 0,
    -- 수량이 바뀔 때마다 1씩 오른다. 0 이면 아직 알린 적이 없다
    version    bigint not null default 0
);
