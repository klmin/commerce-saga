-- 관리자 권한을 누가 언제 누구에게 주고 뺐는지 (ADR 0067). 추가만 한다
create table user_role_changes (
    id         bigint generated always as identity primary key,
    user_id    uuid        not null references users (id),
    role       varchar(20) not null,
    granted    boolean     not null,
    changed_by uuid        not null references users (id),
    changed_at timestamptz not null
);
