-- 게시물 자리에 공지와 팝업을 더한다 (ADR 0059)
alter table posts drop constraint posts_placement_check;
alter table posts drop constraint posts_check1;
-- 공지 본문은 1000자까지 (자리마다의 길이는 PostContent 가 검사한다)
alter table posts alter column description type varchar(1000);
alter table posts add constraint posts_placement_check
    check (placement in ('EVENT', 'HOME_BANNER', 'NOTICE', 'POPUP'));
-- 쿠폰은 이벤트만, 배경색은 배너만(꼭), 주소는 배너(꼭)와 팝업(없어도 됨)만
alter table posts add constraint posts_fields_check
    check ((coupon_id is null or placement = 'EVENT')
        and (tone is not null) = (placement = 'HOME_BANNER')
        and (link_path is not null or placement <> 'HOME_BANNER')
        and (link_path is null or placement in ('HOME_BANNER', 'POPUP')));
