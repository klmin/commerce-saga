-- 리뷰 "도움돼요" (ADR 0052). 한 회원이 리뷰마다 하나. 리뷰를 지우면 함께 지운다
create table review_helpfuls (
    review_id  uuid        not null references reviews (id) on delete cascade,
    user_id    uuid        not null,
    created_at timestamptz not null,
    primary key (review_id, user_id)
);

-- 상품 화면에서 내가 누른 리뷰 찾기
create index idx_review_helpfuls_user_id on review_helpfuls (user_id);
