-- 우리가 코드로 인증한 이메일 (ADR 0044 2절). 소문자로 저장하고 한 이메일은 한 계정에만.
-- 이미 가입한 회원은 비어 있다(내 계정 화면에서 등록)
alter table users add column email             varchar(254);
alter table users add column email_verified_at timestamptz;
alter table users add constraint ck_users_email_verified check ((email is null) = (email_verified_at is null));
create unique index uk_users_email on users (email) where email is not null;
