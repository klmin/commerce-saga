-- 시드 상품 추가와 실제 상품 사진 (ADR 0021). inventory 재고 시드(V11)와 같은 고정 UUID.
-- 가격은 검색 시나리오의 가격 범위(15,000~30,000) 밖, 이름은 검색 시나리오 검색어("마우")와 겹치지 않게
insert into products (id, name, description, price, on_sale, category_code, created_at, updated_at) values
    ('01900000-0000-7000-8000-000000000013', '블루투스 헤드폰', '귀를 덮는 오버이어, 접어서 보관', 89000, true, 'digital', now(), now()),
    ('01900000-0000-7000-8000-000000000014', '블루투스 스피커', '생활 방수, 1회 충전 12시간', 49900, true, 'digital', now(), now()),
    ('01900000-0000-7000-8000-000000000015', '스탠드 선풍기', '높이 조절, 3단 바람', 59000, true, 'appliance', now(), now()),
    ('01900000-0000-7000-8000-000000000016', '토스터', '2구, 굽기 7단계', 36000, true, 'appliance', now(), now()),
    ('01900000-0000-7000-8000-000000000017', '커피메이커', '12잔 용량, 유리 서버', 64000, true, 'appliance', now(), now()),
    ('01900000-0000-7000-8000-000000000018', '스테인리스 프라이팬', '28cm, 인덕션 사용 가능', 33000, true, 'kitchen', now(), now()),
    ('01900000-0000-7000-8000-000000000019', '줄무늬 쿠션', '리넨 혼방, 45×45cm, 솜 포함', 14900, true, 'living', now(), now()),
    ('01900000-0000-7000-8000-000000000020', '테이블 램프', '돔형 갓, 줄로 켜고 끔', 42000, true, 'living', now(), now()),
    ('01900000-0000-7000-8000-000000000021', '접이식 우산', '버튼 하나로 펴고 접음', 13500, true, 'etc', now(), now()),
    ('01900000-0000-7000-8000-000000000022', '노트북 백팩', '15인치 노트북 수납', 58000, true, 'fashion', now(), now()),
    ('01900000-0000-7000-8000-000000000023', '여행 캐리어', '기내용 20인치, 360도 바퀴', 99000, true, 'fashion', now(), now()),
    ('01900000-0000-7000-8000-000000000024', '아령 세트', '1.8kg 2개', 31000, true, 'sports', now(), now()),
    ('01900000-0000-7000-8000-000000000025', '자몽 샴푸', '시트러스 향, 946ml', 11900, true, 'beauty', now(), now());

-- 사진에 맞춘 설명 (관리자가 고친 설명은 그대로 둔다)
update products set description = '도자기 머그 4개', updated_at = now()
where id = '01900000-0000-7000-8000-000000000008' and description = '도자기 머그 2개';
update products set description = '면 100%, 6장', updated_at = now()
where id = '01900000-0000-7000-8000-000000000009' and description = '면 100%, 4장';
update products set description = '30ml 3개, 아르간·바닐라·코튼', updated_at = now()
where id = '01900000-0000-7000-8000-000000000011' and description = '시어버터, 50ml';

-- 사진: 앱이 시작할 때 저장소에 없으면 올린다(classpath seed-images, ProductImageSeeder).
-- 내용이 달라 새 key 를 쓴다(같은 key 는 길게 캐시된다). 관리자가 사진을 바꾼 상품은 그대로 둔다
update products set image_key = 'products/' || id || '/seed.jpg', updated_at = now()
where id between '01900000-0000-7000-8000-000000000001' and '01900000-0000-7000-8000-000000000025'
  and (image_key is null or image_key = 'products/' || id || '/seed.svg');
