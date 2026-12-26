-- 판매자 답글 (ADR 0053). 리뷰마다 하나라 같은 행에 둔다. 리뷰를 지우면 함께 지워지고, 회원이 리뷰를 고쳐도 남는다
alter table reviews
    add column reply_body varchar(1000),
    -- 답글을 쓰거나 마지막으로 고친 시각과 그 관리자
    add column replied_at timestamptz,
    add column replied_by uuid,
    add constraint reviews_reply_check
        check (num_nonnulls(reply_body, replied_at, replied_by) in (0, 3));
