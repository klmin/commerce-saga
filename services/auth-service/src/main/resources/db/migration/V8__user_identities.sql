-- 소셜 로그인 (ADR 0044 2절). 식별은 (회사, 그 회사의 사용자 id)이고 이메일은 식별 키가 아니다
create table user_identities (
    provider         varchar(20)  not null,   -- GOOGLE (KAKAO, NAVER 는 44-3)
    provider_subject varchar(255) not null,   -- OIDC sub 는 255자까지
    user_id          uuid         not null references users (id),
    linked_at        timestamptz  not null,
    primary key (provider, provider_subject)
);
create index ix_user_identities_user on user_identities (user_id);

-- 소셜로만 가입한 회원은 아이디·비밀번호가 없다. 둘은 함께 있거나 함께 없다.
-- "로그인 수단이 하나 이상"은 테이블을 넘는 규칙이라 도메인이 지킨다
alter table users alter column login_id drop not null;
alter table users alter column password_hash drop not null;
alter table users add constraint ck_users_password_login check ((login_id is null) = (password_hash is null));
