# ADR 0044. 소셜 로그인(Google·Kakao·Naver)은 auth-service 가 중개하고, 계정은 우리가 인증한 이메일로 잇는다

- 상태: 제안 (2026-12-21). 구현하고 EC2 에서 켬(2026-12-24). 실제 메일함에 코드가 오는지 확인하면 채택
- 날짜: 2026-12-21
- 잇는 것: [PROGRESS 4-11절](../PROGRESS.md) "후속 30 소셜 로그인·이메일 인증"

## 배경

로그인은 자체 회원(아이디·비밀번호) 하나다(ADR 0017).

```
users(id, login_id, password_hash, status, …)   ← 이메일 없음
```

- 이메일이 없어서 **비밀번호 찾기를 만들 수 없다**
- 국내 서비스의 기본인 소셜 로그인(Google·Kakao·Naver)이 없다
- 소셜을 붙이면 "같은 사람의 여러 로그인 수단"을 어떻게 한 계정으로 잇는지 정해야 한다. 각 회사의 사용자 id 는 그 회사 안에서만 통하고, 서로를 알아보는 공통 값이 없다
  - 국내 실서비스는 본인인증 CI(PASS 등)나 휴대폰 번호로 같은 사람을 찾는다. 둘 다 사업자 계약·문자 발송 비용이 들어 여기서는 쓰지 않는다
  - 남는 단서는 이메일이다. 다만 Google·Kakao 는 이메일 검증 여부를 알려 주고 Naver 는 알려 주지 않는다

## 결정

### 1. auth-service(SAS)가 소셜 로그인을 중개한다. 토큰은 지금처럼 우리 것

```
브라우저 → Gateway(BFF) → auth-service ─┬─ 아이디/비밀번호 (지금)
                                        ├─ Google (OIDC)
                                        ├─ Kakao  (OIDC)
                                        └─ Naver  (OAuth2, user-info 응답 변환)
```

- auth-service 의 로그인 화면(`/signin`)에 소셜 버튼을 둔다. 소셜 로그인이 끝나도 SSO 세션·토큰은 auth-service 가 만든다(`sub` = 우리 UUID). **Gateway·다른 서비스는 바뀌지 않는다**
- 경로는 `/social/authorization/{provider}`·`/social/callback/{provider}` 로 따로 둔다. Gateway 의 `/oauth2/authorization/*`·`/login/oauth2/code/*`, SAS 의 `/oauth2/*` 와 겹치지 않게 하려는 것이다
  - 새 공개 경로라 서버 경로 목록 세 곳(EC2 Terraform `sas_paths`·CloudFront 동작, `Caddyfile.host`, EKS `HTTPRoute`)에 `/social/*` 를 더한다(ADR 0042 "남는 한계")
- 받는 정보는 회사의 사용자 id 와 이메일만. 닉네임·프로필은 받지 않는다
- client secret 은 저장소에 두지 않는다(EC2 SSM, EKS Secret). 로컬·CI 는 가짜 OIDC 서버(`mock-oauth2-server` 컨테이너)로 흐름을 검증한다. 실제 세 회사 로그인은 EC2 에서만

### 2. 데이터: 로그인 수단은 `user_identities`, 이메일은 `users` 에 하나

```sql
alter table users add column email             varchar(254);  -- 소문자로 저장
alter table users add column email_verified_at timestamptz;
alter table users alter column login_id      drop not null;    -- 소셜로만 가입한 회원
alter table users alter column password_hash drop not null;
create unique index uk_users_email on users (email) where email is not null;

create table user_identities (
    provider         varchar(20)  not null,   -- GOOGLE, KAKAO, NAVER
    provider_subject varchar(100) not null,   -- 그 회사의 사용자 id
    user_id          uuid         not null references users (id),
    linked_at        timestamptz  not null,
    primary key (provider, provider_subject)
);
create index ix_user_identities_user on user_identities (user_id);
```

- 식별은 `(provider, provider_subject)` 로 한다. **이메일은 식별 키가 아니다**(바뀔 수 있고, 회사마다 다를 수 있다)
- `users.email` 은 **우리가 코드로 인증한 이메일**만 넣는다. 한 이메일은 한 계정에만
- "로그인 수단이 하나 이상"(비밀번호 또는 identity)은 도메인 규칙으로 지킨다(테이블을 넘는 제약이라 DB 로는 걸지 않는다)
- 이미 가입한 회원은 이메일이 비어 있다. 강제하지 않고, 내 계정 화면에서 등록하게 한다(등록 전에는 비밀번호 찾기·이메일 연결 안내를 쓸 수 없다)

### 3. 이메일 인증: 6자리 코드, 모든 가입에 필수

- 자체 가입·소셜 가입 모두 이메일을 받고 **우리가 보낸 코드로 인증**해야 가입이 끝난다
- 코드: 6자리, Redis 에 해시로 10분, 틀리면 5번까지, 다시 보내기는 60초 뒤. 용도(`SIGNUP`·`LINK`·`PASSWORD_RESET`)마다 따로
- **가입 여부를 남에게 알려 주지 않는다**: 이메일을 넣으면 있든 없든 똑같이 "코드를 보냈습니다". 이미 가입된 이메일이라는 것은 코드를 넣은 뒤(= 그 메일함 주인에게만) 보여 준다
- 보내기는 이메일·클라이언트 IP 마다 횟수를 제한한다(ADR 0032 의 로그인 잠금과 같은 Redis)
- 회사가 "검증됨"(`email_verified`)이라고 알려 줘도 코드를 생략하지 않는다. 세 회사를 한 흐름으로 다루고, Naver 도 같이 된다

### 4. 소셜 첫 로그인과 이메일이 겹칠 때: 알려 주고, 코드로 확인하면 기존 계정에 잇는다

```
소셜 로그인 성공
 ├ identity 있음 → 그 회원으로 로그인
 └ 없음 → "가입 마무리" 화면 (회사가 준 이메일을 고정해 보임, "다른 이메일 사용"으로 바꿀 수 있음)
          → 코드 발송·확인
          ├ 인증된 이메일이 기존 회원의 것 → "이 이메일로 가입된 계정이 있습니다. 연결할까요?"
          │    └ 연결 → identity 를 기존 회원에 붙이고 로그인
          └ 아니면 → 새 회원 + identity + UserRegistered outbox (한 트랜잭션)
```

- 코드를 받았다는 것이 그 메일함을 **지금** 가진 사람이라는 확인이다. 그래서 묻지 않고 합치지는 않지만, 기존 계정 비밀번호를 다시 묻지도 않는다
- 연결을 거절하면 같은 이메일로 새 계정은 만들 수 없다(한 이메일 한 계정). 다른 이메일을 쓰게 한다
- 가입을 마칠 때까지 회원을 만들지 않는다. 소셜 결과(provider·subject·이메일)는 SSO 세션에 10분 둔다
- 소셜 가입도 지금과 같은 `UserRegistered`(식별자·시각만)를 낸다. 포인트 계정 생성 등은 그대로 이어진다

### 5. 내 계정 화면에서 직접 연결·해제

- 로그인한 상태에서 "카카오 연결" → 카카오 로그인 → 지금 회원에 identity 를 붙인다
- 그 소셜 계정이 **이미 다른 회원에 붙어 있으면 거절**하고 "그 계정으로 로그인해 해제한 뒤 연결하세요"로 안내한다. 옮기면 원래 회원이 로그인 수단을 잃을 수 있고, 두 회원을 합치려면 주문·포인트·쿠폰이 있는 모든 서비스를 거치는 병합 Saga 가 필요하다
- 해제는 로그인 수단이 하나 이상 남을 때만

### 6. 비밀번호 찾기

- 인증된 이메일로 코드 → 새 비밀번호. 바꾸면 그 회원의 모든 로그인 기기를 끝낸다(기기 로그아웃·Back-Channel Logout, ADR 0034·0038 그대로)
- 아이디·비밀번호가 없는 소셜 전용 회원은 대상이 아니다(나중에 내 계정에서 아이디·비밀번호 추가)

### 7. 메일 발송: 포트 하나, 로컬은 Mailpit, EC2 는 Resend(SMTP)

> 2026-12-24 바꿈(사용자 결정): 처음에는 AWS 는 SES 로 통일하려 했다. SES 는 샌드박스를 풀어야 밖의 주소로 보낼 수 있는데, 해제는 AWS 계정 전체의 심사라 이 프로젝트만 보고 신청하기 어렵다. 그래서 EC2 는 Resend 무료 요금제를 SMTP 로 쓴다. SES 어댑터는 지우지 않고 `MAIL_SENDER` 로 고를 수 있게 남긴다

```java
public interface MailSenderPort { void send(Mail mail); }
// SmtpMailSender: spring-boot-starter-mail → Mailpit (로컬·CI·compose 개발 서버), Resend (EC2, 로그인·STARTTLS)
// SesMailSender:  AWS SDK SESv2, 인스턴스 역할(EKS 는 IRSA)로 인증 → 비밀 키 없음
// mail.sender = smtp | ses
```

| 환경 | 메일 | 밖으로 나가나 |
|---|---|---|
| 로컬·CI·compose 개발 서버 | Mailpit (`axllent/mailpit`, SMTP 1025, 화면 8025) | 아니오. 화면·API 로 확인, 시나리오는 Mailpit API 로 코드를 읽는다 |
| EC2 | Resend (`smtp.resend.com:587`, STARTTLS 필수). SES 도 고를 수 있다 | 예 |
| EKS | 아직 끔 | - |

- 보내는 주소 `no-reply@klmin.dev`, `Reply-To: help@klmin.dev`(받기는 Cloudflare Email Routing 이 개인 메일함으로 전달)
- Resend: 도메인 `klmin.dev` 를 확인받고(DNS 는 Cloudflare), API 키가 SMTP 비밀번호다. 키는 보내기 권한만 주고 SecureString 에 둔다. 무료는 하루 100통·한 달 3,000통(2026-12 기준, 받은 메일도 센다. 받기는 Cloudflare 라 쓰지 않는다)
- SMTP 서버가 TLS 를 받지 않으면 API 키를 평문으로 보내지 않고 실패한다(`starttls.required`)
- SES(선택): 도메인 identity(Easy DKIM CNAME 셋을 Cloudflare 에), 반송 주소 `mail.klmin.dev`(MX·SPF. 루트의 MX·SPF 는 Email Routing 이 쓰므로 서브도메인), DMARC
- SES 샌드박스에서는 검증된 도메인(`@klmin.dev`) 주소로만 받는다. 샌드박스 해제는 계정 전체 설정이라 관리자가 한다
- 발송은 트랜잭션 밖에서 한다. 코드를 저장한 뒤 보내고, 실패하면 화면에서 "다시 보내기". 메일은 서비스 간 메시지가 아니라 outbox 를 거치지 않는다

### 8. 휴대폰·본인인증은 하지 않는다

문자 발송 비용·발신번호 등록, CI 는 사업자 계약이 필요하다. 실서비스라면 가입 마무리에서 본인인증으로 CI 를 받아 같은 사람을 찾는다. 지금은 포트도 만들지 않는다(쓰는 곳이 생길 때)

## 고려한 다른 안

- **이메일이 같으면 묻지 않고 합치기**: 편하지만, 이메일의 옛 주인(재사용·퇴사 메일)이나 검증하지 않는 회사의 이메일로 남의 계정에 들어갈 수 있다
- **회사가 "검증됨"이면 코드 생략**: Google·Kakao 만 되고 Naver 는 안 되어 흐름이 둘이 된다
- **Gateway 에 소셜을 직접**(`oauth2Login` 공급자 추가): 서비스가 회사마다 다른 토큰·사용자 id 를 알아야 하고, SSO·기기 관리(auth-service)와 갈라진다
- **Keycloak 같은 IdP 로 중개**: 소셜 중개는 기본 기능이지만 auth-service(SAS)와 회원 저장소가 둘이 된다(ADR 0017 에서 SAS 로 정함)
- **EC2 메일을 SES 로**: 비밀 키 없이 인스턴스 역할로 보내는 것이 장점이라 처음에 골랐다. 샌드박스 해제가 계정 전체의 심사라 2026-12-24 에 Resend 로 바꿨다(7절). 해제된 계정이라면 SES 가 낫고, 바꾸기는 설정(`MAIL_SENDER=ses`)이다
- **휴대폰 인증**: 8절
- **계정 병합**: 5절

## 남는 한계

- 기존 회원은 이메일을 등록하기 전까지 비밀번호 찾기·이메일 연결 안내를 쓸 수 없다
- 같은 사람이 이메일을 달리 쓰면 두 계정이 된다. 직접 연결로만 잇는다(병합 없음)
- 실제 Google·Kakao·Naver 로그인은 CI 에서 자동으로 검증하지 않는다(가짜 OIDC 서버로 흐름만)
- Kakao 이메일은 비즈 앱 전환이 필요하고, Naver 는 검수 전 등록한 테스트 계정만 로그인된다. 그래서 실제 사이트에서는 Naver 를 끈다(2026-12-28 사용자 결정, 사이트 설정에서 `AUTH_NAVER_*` 두 줄을 뺌). 코드는 남겨 검수를 받으면 설정만으로 다시 켠다
- Resend 무료 한도(하루 100통)를 넘으면 그날은 코드 메일이 가지 않아 가입·비밀번호 찾기가 막힌다. 로그인은 된다
- SES 를 고르면 샌드박스를 풀기 전에는 `@klmin.dev` 가 아닌 주소로 메일을 보내지 못한다
- 등록한 이메일을 바꾸거나 소셜 전용 회원이 아이디·비밀번호를 더하는 화면은 아직 없다
- 공개 경로 `/social/*` 가 서버 경로 목록 세 곳에 더해진다

## 구현 메모

| 단계 | 내용 |
|---|---|
| 44-1a | 메일 포트·SMTP 어댑터·Mailpit(compose), 이메일 코드·횟수 제한(Redis), 가입에 이메일 인증, Flyway(이메일 컬럼), `/account/*` 경로, 시나리오 31(Mailpit API 로 코드 읽기) |
| 44-1b | 비밀번호 재설정(코드는 가입한 메일함에만, 아이디도 함께 안내), 모든 기기 로그아웃, 계정 화면의 입력 규칙·칸별 오류·비밀번호 보기, 시나리오 32 |
| 44-2a | 닉네임(아래): `users.nickname`, ID token `nickname` → `/api/me` → 화면 헤더 |
| 44-2b | `user_identities`, 소셜 로그인(Google 먼저)과 가입 마무리·이메일 겹침 연결, 가짜 OIDC 서버로 시나리오, `/social/*` 경로 세 곳 |
| 44-3 | Kakao(OIDC)·Naver(OAuth2 변환) |
| 44-4 | 내 계정 화면: 이메일 등록, 로그인 수단 연결·해제, 닉네임 변경 |
| 44-5 | EC2: SMTP 로그인·STARTTLS(Resend), SES 어댑터(선택), 도메인 확인·DNS, SMTP 비밀번호(SSM), 세 회사 앱 등록과 client secret(SSM), CloudFront `/account/*`·`/social/*` 동작, 이메일 인증·내 계정 메뉴 켜기 |

- 이메일 인증은 `auth.email-verification.enabled` 로 켜고 끈다. 로컬·CI·compose 는 켜고, 메일을 보낼 수 없는 EC2·k8s 는 44-5 까지 끈다(그동안 이메일 없이 가입). 화면은 `GET /csrf` 의 `emailVerification` 으로 칸을 보일지 정한다
- 코드는 아이디·비밀번호 확인이 끝난 뒤에 쓴다. 아이디가 겹쳐 거절되면 같은 코드로 다시 가입할 수 있다
- 보내기 제한: 같은 이메일 60초에 한 번·한 시간에 5번, 한 클라이언트(IP) 한 시간에 20번. 발송이 실패하면 60초를 기다리지 않는다
- 비밀번호 재설정: 화면이 `POST /account/password-resets/codes`(202) 와 `POST /account/password-resets`(204)를 fetch 로 부른다. 폼 POST 와 달리 틀려도 입력이 남는다. 가입(`POST /signup`)도 화면은 같은 방식이다
  - 가입되지 않은 이메일에도 메일은 보낸다("가입된 계정이 없습니다", 코드 없음). 응답과 걸리는 시간으로 가입 여부가 드러나지 않고, 다른 이메일로 가입한 사람은 이유를 안다. 로그인은 아이디로 하므로 가입한 메일함에는 아이디도 알린다
  - 순서는 코드 확인 → 비밀번호 저장 → 모든 기기 로그아웃 → 로그인 실패 횟수 지우기. 기기를 먼저 끝내면 그사이 옛 비밀번호로 다시 로그인할 수 있다. 기기를 끝내다 실패하면 오류로 알리고, 새 코드로 다시 하면 남은 기기를 끝낸다
  - 바꾼 뒤 자동으로 로그인하지 않는다. 앱에서 시작한 로그인이면 저장된 인가 요청이 남아 새 비밀번호로 로그인하면 이어진다
  - 보내기 횟수는 가입 코드와 함께 센다. 이메일 인증을 끈 환경에서는 링크를 보이지 않는다
- 닉네임(2026-12-23 사용자 결정): 화면에 아이디 대신 보일 이름. 소셜로만 가입한 회원은 아이디가 없어 소셜 로그인보다 먼저 넣는다(44-2a). 직접 정하기는 44-2b·44-4
  - 모든 회원이 가질 값으로, 가입할 때 무작위로 만든다: `형용사동물네자리숫자`(예: `느긋한고래4821`). 아이디·이메일이나 소셜 프로필의 이름은 쓰지 않는다. 기존 회원은 열의 기본값(행마다 무작위)으로 채운다
  - 중복을 허용한다(식별자는 userId). 가입 폼에서는 묻지 않고, 소셜 가입 마무리 화면에서 고칠 수 있게 채워 두며, 내 계정에서 언제든 바꾼다
  - 직접 정하면 2~20자, 한글·영문·숫자·밑줄. 앞뒤 공백은 지우고 가운데 공백은 받지 않는다(2026-12-24 사용자 결정. 예전에 만든 공백 있는 이름도 붙였다: 2026-12-27 사용자 결정, auth V10). "관리자"·"운영자"·"Orderly" 가 든 이름은 받지 않는다
- 소셜 로그인(44-2b)
  - 회사가 확인한 사용자는 우리 회원이 아니다. 세션의 로그인 정보로 두지 않고, 회원을 찾거나 가입·연결을 마친 뒤에만 로그인시킨다. 그 사이의 상태(회사·`sub`·이메일·인증 여부)는 세션에 10분 두고 단계마다 늘린다. 코드를 다시 보내면 앞서 인증한 이메일은 버린다
  - 이미 로그인한 브라우저에서 모르는 소셜 계정으로 돌아오면 가입을 시작하지 않고 원래 화면으로 보낸다. 로그인한 계정에 잇는 것은 내 계정 화면(44-4)의 일이다
  - 화면은 `/social-signup` 하나이고 단계는 서버의 `GET /social/signup` 이 정한다(새로고침해도 이어짐). 이미 가입된 이메일인지는 코드를 맞힌 뒤에만 알려 준다
  - 코드의 용도는 `SOCIAL` 로 따로 둔다. 가입·비밀번호 재설정 코드로는 소셜 가입을 마칠 수 없고 그 반대도 같다
  - `provider_subject` 는 255자(OIDC `sub` 의 상한). 회사의 토큰은 사용자를 확인한 뒤 버린다
  - 소셜로만 가입한 회원은 아이디·비밀번호가 함께 비어 있다(DB check). ID token 에 `preferred_username` 이 없고, 비밀번호 재설정은 거절하고 소셜로 로그인하라는 메일을 보낸다
  - `AUTH_GOOGLE_CLIENT_ID` 가 비었거나 이메일 인증을 끈 환경은 소셜 로그인이 꺼지고 버튼도 없다(`GET /csrf` 의 `socialProviders`). EC2·k8s 는 44-5 까지 꺼 둔다
- Kakao·Naver(44-3)
  - Kakao 는 Google 과 같은 OIDC 라 설정만 다르다. 클라이언트 시크릿은 본문(`client_secret_post`)으로만 받아 세 회사 모두 그렇게 보낸다. `scope` 는 쉼표로 나눈다
  - Naver 는 토큰 요청에도 `state` 를 보내고, 사용자 정보 API(`/v1/nid/me`)의 `response.id`·`response.email` 로 확인한다. 앞에서 변환하므로 뒤의 가입·연결은 회사를 가리지 않는다
  - Kakao 의 이메일(`account_email`)은 비즈 앱만 동의 항목으로 켤 수 있다. 전환 전에 켜려면 `AUTH_KAKAO_SCOPES=openid`(이메일을 직접 넣는다). 이메일은 어느 회사든 없을 수 있고, 그때도 가입 마무리 화면에서 넣어 인증한다
  - Naver 의 받을 항목은 콘솔에서 정하므로 `scope` 를 보내지 않는다. PKCE 매개변수를 보내도 실제 Kakao·Naver 로그인이 된다(2026-12-24, 44-5)
  - 켜고 끄기는 회사마다 따로다(`AUTH_<회사>_CLIENT_ID`). 버튼 색은 회사의 버튼 지침을 따른다
- 내 계정(44-4)
  - 화면은 `/my-account`, API 는 `/account/profile`·`nickname`·`email`·`identities/{회사}`. 사용자 화면의 메뉴는 `GET /account/login` 을 연다(로그인을 거쳐 돌아온다)
  - 연결은 CSRF 토큰이 있는 `POST /account/identities/{회사}` 가 세션에 표시(회원·회사·10분, 한 번)를 남긴 뒤에만 된다. 회사로 보내는 주소는 GET 이라, 표시가 없으면 다른 사이트가 그 주소를 열게 해 공격자의 소셜 계정을 붙일 수 있다
  - 같은 회사의 계정은 하나만 연결한다. 가입 마무리의 이메일 연결로 둘이 붙었으면 하나의 수단으로 세고 함께 해제한다
  - 회원을 고칠 때는 행을 잠근다. 동시에 온 비밀번호 재설정을 옛 값으로 덮어쓰지 않고, 수단 둘을 동시에 해제해 하나도 남지 않는 일이 없다
  - 이메일은 비어 있을 때만 등록한다. 바꾸기는 비밀번호 재설정의 수신처를 바꾸는 일이라 본인 재확인과 함께 정해야 하고, 지금은 없다
  - 바꾼 닉네임은 다른 화면을 열거나 새로고침하면 바로 보인다(2026-12-24 사용자 결정, 전에는 토큰 갱신까지 최대 15분). ID token 은 만들 때의 값이라, Gateway 의 `/api/me` 가 세션의 access token 으로 SAS `/userinfo` 에 지금 닉네임을 묻는다
    - 이름은 화면에만 쓴다. auth-service 가 (토큰 갱신까지 합쳐) 2초 안에 답하지 못하면 ID token 의 이름으로 답해 `/api/me` 가 auth-service 장애에 묶이지 않는다. 로그인이 이미 끝난 세션(refresh 거절)이면 다른 API 처럼 401
  - EC2 는 CloudFront 에 `/account/*` 를 적용하는 44-5 까지 메뉴를 감춘다(`GATEWAY_ACCOUNT_PAGE=false`)
- EKS 에서 켜기: 메일은 SES 로 보내고 키 대신 auth-service 의 ServiceAccount 에 연결한 역할을 쓴다(Pod Identity, [deploy/README.md](../../deploy/README.md)). 소셜 로그인은 켜지 않는다
- EC2 에서 켜기(44-5)
  - `auth.mail.sender`(`MAIL_SENDER`)로 `smtp`·`ses` 를 고른다(Terraform 은 `mail_smtp` 가 있으면 smtp, 없으면 ses). SES 는 키 없이 인스턴스 역할로 부르고, 역할은 보내는 주소 하나(`ses:FromAddress`)로만 보낼 수 있다
  - SMTP(2026-12-24 추가): 비밀번호는 SecureString `/commerce-saga/ec2/smtp-password` 에서 `deploy.sh` 가 읽어 auth-service 로만 넘긴다. EC2 의 compose 는 STARTTLS 를 늘 켠다. 주소·아이디·비밀번호 파라미터 중 하나라도 없으면 컨테이너를 바꾸기 전에 멈춘다
  - Terraform `email_verification` 하나로 이메일 인증·비밀번호 찾기·내 계정 메뉴를 함께 켠다. 기본은 꺼짐이라 코드가 먼저 배포되어도 사이트는 그대로다. 콘솔로 만든 실제 환경은 같은 모양을 손으로 만들고, CloudFront·ALB 의 `/account/*`·`/social/*` 를 사이트 설정보다 먼저 넣는다
  - 소셜은 `social_providers` 에 적은 회사만 켜진다. client-id 는 사이트 설정, client secret 은 토스 비밀 키처럼 SecureString 에서 `deploy.sh` 가 읽어 auth-service 로만 넘긴다. 시크릿이 없거나 설정이 일부만 있으면 컨테이너를 바꾸기 전에 멈춘다
  - SES 샌드박스에서 켜면 검증된 도메인 밖의 주소로는 가입·비밀번호 찾기를 할 수 없다(메일이 거절되어 503). 밖의 사람도 가입하게 하려면 샌드박스 해제가 먼저다
  - 2026-12-24 EC2 에서 켬: 메일은 Resend, 소셜은 세 회사 모두. Kakao 는 비즈 앱이 아니라 `openid` 만 받고 이메일은 직접 넣는다
    - 확인함: 세 회사의 실제 로그인, 한 계정에 셋 모두 연결(사용자), 코드 요청 202(Resend 시험 주소)
    - 아직: 실제 메일함에 코드가 오는지, 연결 해제
  - EKS 는 아직 끈 채다. 켜려면 IRSA 와 AWS SDK 의 STS 모듈이 필요하다
- 순서는 후속 29(토스 결제, ADR 0043) 다음
- AWS 권한: kyungmin 에 `klmin.dev` identity 한정 SES 설정 권한(요청함, 2026-12-21), 앱 서버 역할은 44-5 때 SMTP 비밀번호·client secret 파라미터의 `ssm:GetParameter` 만 더한다(SES 를 고르면 `ses:SendEmail`)
