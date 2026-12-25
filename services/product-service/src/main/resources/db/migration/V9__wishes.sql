-- 찜 (ADR 0050). 회원은 auth-service 가 주인이라 id 만 둔다. 검색 CDC(table.include.list = products)와 무관하다
create table wishes (
    user_id    uuid        not null,
    product_id uuid        not null references products (id),
    created_at timestamptz not null,
    primary key (user_id, product_id)
);

create index idx_wishes_user_id_created_at on wishes (user_id, created_at desc);
