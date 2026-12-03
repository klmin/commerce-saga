-- 품절 읽기 모델 (ADR 0025): "살 수 있음(available > 0) ↔ 품절" 전환마다 1씩 오르는 값. 전환을 일으킨 UPDATE 안에서 올린다.
-- 받는 쪽(search)은 이 값보다 큰 이벤트만 반영해 늦게 온·중복된 이벤트를 거른다.
-- 0 = 아직 한 번도 알리지 않음. 그중 가용이 있는 행은 앱의 알림 스케줄러가 version 1(살 수 있음)로 알린다
-- (outbox 는 OutboxWriter 로만 쓴다. 마이그레이션이 직접 넣으면 Debezium 모드의 "넣고 지운다"를 지킬 수 없다)
alter table stocks add column availability_version bigint not null default 0;
