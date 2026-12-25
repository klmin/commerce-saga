-- 상품 평가·리뷰 (ADR 0051). 한 회원이 상품마다 하나. body 가 비면 별점만 남긴 평가다
create table reviews (
    id         uuid          primary key,
    product_id uuid          not null,
    user_id    uuid          not null,
    rating     smallint      not null check (rating between 1 and 5),
    body       varchar(1000) not null,
    created_at timestamptz   not null,
    updated_at timestamptz   not null,
    -- 관리자가 숨긴 시각과 그 관리자. 숨긴 리뷰는 목록과 평점에서 빠지고 쓴 사람이 바꾸거나 지울 수 없다
    hidden_at  timestamptz,
    hidden_by  uuid,
    check ((hidden_at is null) = (hidden_by is null)),
    unique (product_id, user_id)
);

-- 상품 화면의 리뷰 목록 (최신순)
create index idx_reviews_product_id_created_at on reviews (product_id, created_at desc, id)
    where body <> '' and hidden_at is null;
-- 관리자 목록 (최근에 쓰거나 고친 순서)
create index idx_reviews_updated_at on reviews (updated_at desc, id);
