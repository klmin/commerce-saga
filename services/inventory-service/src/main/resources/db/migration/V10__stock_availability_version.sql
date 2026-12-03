-- 품절 읽기 모델 (ADR 0025): "살 수 있음(available > 0) ↔ 품절" 전환마다 1씩 오르는 값. 전환을 일으킨 UPDATE 안에서 올린다.
-- 받는 쪽(search)은 이 값보다 큰 이벤트만 반영해 늦게 온·중복된 이벤트를 거른다
alter table stocks add column availability_version bigint not null default 0;

-- 처음 한 번: 지금 있는 행마다 지금 상태를 version 1 로 알린다. 이벤트 id 는 UUIDv7 (Postgres 18 uuidv7()).
-- 스케줄러 relay 는 이 행들을 읽어 보내고 지운다. Debezium relay 는 slot 이 있으면 WAL 로, 커넥터를 처음 등록하면
-- 스냅샷(snapshot.mode=initial)으로 보낸다. 이 행들은 지우지 않고 남는다(다시 보내도 같은 version 이라 받는 쪽이 건너뜀)
update stocks set availability_version = 1;

insert into outbox (id, aggregatetype, aggregateid, type, payload)
select uuidv7(), 'inventory.events', product_id::text, 'StockAvailabilityChanged',
       jsonb_build_object('productId', product_id,
                          'inStock', available > 0,
                          'version', availability_version,
                          'occurredAt', to_char(now() at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
from stocks;
