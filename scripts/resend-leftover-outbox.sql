-- Debezium relay 인데 outbox 테이블에 남은 행을 다시 내보낸다 (서비스 DB 마다 실행. 0행이면 아무것도 하지 않는다)
--   스케줄러 relay 에서 바꿀 때 스케줄러가 못 보낸 행이 남을 수 있다. 커넥터는 스냅숏을 뜨지 않아 그 행을 읽지 않는다 (ADR 0004 위험 5)
-- 같은 id 로 다시 넣고 지워 WAL 로 내보내므로, 이미 나간 메시지여도 컨슈머가 거른다
-- 준비: 이 DB 의 outbox 커넥터가 RUNNING 이고, 스케줄러 relay 로 도는 인스턴스가 없다
begin;
create temp table leftover on commit drop as select * from outbox;
delete from outbox where id in (select id from leftover);
insert into outbox select * from leftover order by created_at, id;
delete from outbox where id in (select id from leftover);
commit;
