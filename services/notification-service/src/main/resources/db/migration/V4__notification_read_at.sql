-- 읽은 시각 (ADR 0026 7절). null 이면 안 읽음.
-- 이미 있던 알림은 읽은 것으로 둔다: 기본값을 잠깐 두어 기존 행을 마이그레이션 시각으로 채우고(테이블을 다시 쓰지 않는다) 바로 없앤다
alter table notifications add column read_at timestamptz default now();
alter table notifications alter column read_at drop default;

-- 안 읽은 개수는 화면을 옮길 때마다 세므로 안 읽은 행만 담는 인덱스로
create index idx_notifications_unread on notifications (user_id, id) where read_at is null;
