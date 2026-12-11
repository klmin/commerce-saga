-- 후속 22: 전달에 실패한 OIDC Back-Channel Logout 을 다시 보낼 목록 (ADR 0035).
-- 클라이언트(Gateway 등록)마다 한 행. 스케줄러가 next_attempt_at 이 지난 행을 FOR UPDATE SKIP LOCKED 로 집어 보내고,
-- 성공하거나 deadline(로그아웃 + access token 수명)이 지나면 지운다. 서비스 밖으로 나가지 않는 행이라 id 는 bigint
create table backchannel_logout_retry (
    id              bigint generated always as identity primary key,
    client_id       varchar(100) not null,
    user_id         uuid         not null,
    -- 끝난 SSO 세션 식별자. sid 없는(sub 만) 알림은 다시 보내지 않으므로 늘 있다
    sid             varchar(100) not null,
    -- 다시 보낸 횟수 (처음 한 번은 세지 않는다)
    attempts        int          not null default 0,
    next_attempt_at timestamptz  not null,
    deadline        timestamptz  not null,
    created_at      timestamptz  not null
);

create index idx_backchannel_logout_retry_next on backchannel_logout_retry (next_attempt_at);
