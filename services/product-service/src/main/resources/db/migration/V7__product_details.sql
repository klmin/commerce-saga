-- 상품 상세 정보 (ADR 0047): 상세 설명과 상품 정보 표. 상세 화면만 읽어 products 와 따로 둔다.
-- products 행을 바꾸지 않으므로 검색 CDC(커넥터 table.include.list = products)와 무관하다. 쓴 상품만 행이 있다
create table product_details (
    product_id uuid          primary key references products (id),
    body       varchar(2000) not null,
    -- [{"name": "소재", "value": "스테인리스"}, …] 적은 순서 그대로. 항목으로 찾거나 거르지 않아 통째로 읽고 쓴다
    specs      jsonb         not null check (jsonb_typeof(specs) = 'array'),
    updated_at timestamptz   not null
);

-- 관리 이력: 상세 정보 변경과 전·후 값 {"body": …, "specs": […]}. 다른 이력은 null
alter table product_audit_log drop constraint product_audit_log_action_check;
alter table product_audit_log add constraint product_audit_log_action_check
    check (action in ('REGISTERED', 'DESCRIBED', 'PRICE_CHANGED', 'SALE_STATUS_CHANGED', 'IMAGE_CHANGED',
                      'DETAIL_CHANGED'));
alter table product_audit_log
    add column before_detail jsonb,
    add column after_detail  jsonb;
