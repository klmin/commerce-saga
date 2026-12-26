-- 마지막으로 알린 상품별 평점 합계 (ADR 0054). 숨긴 리뷰는 세지 않는다.
-- 행은 앱이 만든다: 이미 있는 리뷰의 상품은 맞추기 스케줄러가 배포 뒤에 채우고 알린다
create table product_ratings (
    product_id uuid   primary key,
    -- 평가 수(별점만 남긴 것 포함), 별점의 합, 글이 있는 평가 수
    ratings    bigint not null default 0,
    rating_sum bigint not null default 0,
    reviews    bigint not null default 0,
    -- 합계가 바뀔 때마다 1씩 오른다. 0 이면 아직 알린 적이 없다
    version    bigint not null default 0
);
