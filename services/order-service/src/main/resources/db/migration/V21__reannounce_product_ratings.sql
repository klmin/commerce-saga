-- 검색의 별점순이 점수 대신 평균과 리뷰 수를 쓴다 (ADR 0054 결정 3). 이미 색인한 상품도 다시 알리게 마지막으로 알린 합계를 비운다.
-- 맞추기 스케줄러가 지금 리뷰와 다른 것을 보고 다음 version 으로 보낸다. version 은 그대로 이어 간다.
-- EC2 배포는 search-service 를 order-service 보다 먼저 바꾸므로 새 버전이 받는다
update product_ratings set ratings = 0, rating_sum = 0, reviews = 0;
