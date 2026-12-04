#!/usr/bin/env bash
# 상품마다 지금의 "살 수 있음 ↔ 품절" 상태를 inventory.events 로 다시 보낸다 (후속 13, ADR 0025)
#
# 언제: 검색 색인을 잃었거나(ES 볼륨 삭제·새 색인) 재고 이벤트를 놓쳤을 때. 평소에는 필요 없다
# 어떻게: inventory_db 의 stocks 행마다 지금 상태와 지금 availability_version 으로 StockAvailabilityChanged 를 outbox 에
#   넣는다. version 이 같으므로 이미 반영된 곳에서는 건너뛰고, 잃은 곳만 채워진다. 전환이 한 번도 없었던 행(version 0,
#   관리자가 만들고 아직 입고하지 않은 상품)은 보내지 않는다. 받는 쪽은 재고 정보가 없으면 품절로 본다
#   Debezium relay(이 DB 에 outbox replication slot 이 있음)면 OutboxWriter 처럼 넣고 같은 트랜잭션에서 지운다(WAL 로 나감).
#   스케줄러 relay 면 넣기만 한다(relay 가 읽어 보내고 지운다)
# 실행: scripts/resend-stock-availability.sh
#       k8s: PSQL_EXEC="kubectl -n commerce exec -i postgres-0 -- psql -U postgres" scripts/resend-stock-availability.sh
set -euo pipefail
export MSYS_NO_PATHCONV=1

COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
PSQL_EXEC=${PSQL_EXEC:-docker compose -f $COMPOSE_FILE exec -T -e PGPASSWORD=postgres postgres psql -U postgres}

# shellcheck disable=SC2086
count=$($PSQL_EXEC -d inventory_db -v ON_ERROR_STOP=1 -tA <<'SQL' | tr -d '\r' | grep -E '^[0-9]+$' | tail -1
begin;
create temp table resend on commit drop as
  select uuidv7() as id, product_id, available > 0 as in_stock, availability_version as version
  from stocks where availability_version > 0;
insert into outbox (id, aggregatetype, aggregateid, type, payload)
  select id, 'inventory.events', product_id::text, 'StockAvailabilityChanged',
         jsonb_build_object('productId', product_id, 'inStock', in_stock, 'version', version,
                            'occurredAt', to_char(now() at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
  from resend;
delete from outbox where id in (select id from resend)
  and exists (select 1 from pg_replication_slots
              where database = current_database() and slot_name like '%outbox_slot');
select count(*) from resend;
commit;
SQL
)
echo "inventory.events 로 다시 보냄: 상품 ${count:-0}건 (검색 반영은 몇 초 뒤)"
