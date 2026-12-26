#!/usr/bin/env bash
# 상품마다 마지막으로 알린 평점 합계를 review.events 로 다시 보낸다 (ADR 0054)
#
# 언제: 검색 색인을 잃었거나(ES 볼륨 삭제·새 색인) 평점 이벤트를 놓쳤을 때. 평소에는 필요 없다
# 어떻게: order_db 의 product_ratings 행을 같은 version 으로 outbox 에 넣는다. 이미 반영된 곳에서는 건너뛰고, 잃은 곳만 채워진다.
#   지금 리뷰와 다른 합계는 order-service 의 맞추기 스케줄러가 새 version 으로 따로 알린다.
#   Debezium relay(이 DB 에 outbox replication slot 이 있음)면 OutboxWriter 처럼 넣고 같은 트랜잭션에서 지운다(WAL 로 나감).
#   스케줄러 relay 면 넣기만 한다(relay 가 읽어 보내고 지운다)
# 실행: scripts/resend-product-ratings.sh
#       k8s: PSQL_EXEC="kubectl -n commerce exec -i postgres-0 -- psql -U postgres" scripts/resend-product-ratings.sh
set -euo pipefail
export MSYS_NO_PATHCONV=1

COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
PSQL_EXEC=${PSQL_EXEC:-docker compose -f $COMPOSE_FILE exec -T -e PGPASSWORD=postgres postgres psql -U postgres}

# shellcheck disable=SC2086
count=$($PSQL_EXEC -d order_db -v ON_ERROR_STOP=1 -tA <<'SQL' | tr -d '\r' | grep -E '^[0-9]+$' | tail -1
begin;
create temp table resend on commit drop as
  select uuidv7() as id, r.* from product_ratings r where version > 0;
insert into outbox (id, aggregatetype, aggregateid, type, payload)
  select id, 'review.events', product_id::text, 'ProductRatingChanged',
         jsonb_build_object('productId', product_id, 'ratings', ratings, 'ratingSum', rating_sum, 'reviews', reviews,
                            'version', version,
                            'occurredAt', to_char(now() at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
  from resend;
delete from outbox where id in (select id from resend)
  and exists (select 1 from pg_replication_slots
              where database = current_database() and slot_name like '%outbox_slot');
select count(*) from resend;
commit;
SQL
)
echo "review.events 로 다시 보냄: 상품 ${count:-0}건 (검색 반영은 몇 초 뒤)"
