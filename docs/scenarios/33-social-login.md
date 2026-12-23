# 시나리오 33. 소셜 로그인 (후속 30, 44-2b·44-3)

"Google·카카오·네이버로 계속하기"로 가입·로그인하고, 이메일이 기존 회원과 같으면 확인한 뒤 그 계정에 연결한다([ADR 0044](../adr/0044-social-login-email-verification.md) 1~4절).
로컬·CI 는 세 회사 자리에 가짜 OIDC 서버(`mock-oidc`, http://localhost:8099)를 둔다. 실제 회사의 로그인은 자동으로 확인하지 않는다.

| | 확인하는 것 |
|---|---|
| 33a 첫 로그인 | 회사에서 돌아오면 `/social-signup`. 아직 로그인된 것이 아니고(`/sessions` 401), 이메일을 인증하기 전에는 가입도 409. 코드를 맞히고 닉네임을 정하면 가입되고 로그인된다 |
| 33b 다음 로그인 | 가입 화면 없이 바로 로그인된다. 회원은 이메일이 아니라 회사의 사용자 id(`sub`)로 찾으므로 회사 이메일이 바뀌어도 같다 |
| 33c 연결 | 가입된 이메일인지는 코드를 맞힌 뒤에만 알려 준다. 새로 가입은 409, 연결하면 그 회원으로 로그인되고 비밀번호 로그인도 그대로다 |
| 33d 취소 | 회사 화면에서 취소하면 `/signin?error=social` |
| 33e 카카오·네이버 | 카카오(OIDC)·네이버(사용자 정보 API)도 같은 흐름으로 가입하고 다시 오면 바로 로그인된다. 사용자 id 가 같아도 회사가 다르면 다른 사람이다 |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
(set -a; . infra/mock-oidc.env; set +a; ./gradlew :services:auth-service:bootRun)
bash scripts/smoke-social-login.sh
```

화면으로 볼 때는 `pnpm dev:auth` 를 함께 띄우고 http://localhost:5175/signin 에서 누른다. 가짜 회사 화면에는 아무 사용자 이름과
claims `{"email":"me@example.com"}` 을 넣는다(네이버는 `{"response":{"id":"n-1","email":"me@example.com"}}`). 코드는 Mailpit(http://localhost:8025)에 온다.

## 결과

2026-12-23 로컬에서 33a~33e 모두 통과.

```
== 33a. 첫 로그인은 이메일 코드와 닉네임으로 가입한다
  ok  구글 로그인 뒤 화면 → /social-signup
  ok  아직 로그인되지 않았다 → 401
  ok  이메일 인증 전 가입 → 409
  ok  코드 요청 (social_1798040918_27121@example.com) → 202
  ok  맞는 코드 → 200
  ok  이미 가입된 이메일인가 → false
  ok  가입 → 200
  ok  로그인됐다 → 200
== 33b. 다음부터는 바로 로그인된다. 회사의 이메일이 바뀌어도 같은 회원이다
  ok  가입 화면으로 가지 않는다 → no
  ok  로그인됐다 → 200
== 33c. 이메일이 기존 회원과 같으면 코드를 맞힌 뒤 알리고, 연결하면 그 회원이다
  ok  구글 로그인 뒤 화면 → /social-signup
  ok  코드 요청 (soc_1798040918_27121@example.com) → 202
  ok  맞는 코드 → 200
  ok  이미 가입된 이메일인가 → true
  ok  새로 가입은 거절 → 409
  ok  연결 → 200
  ok  로그인됐다 → 200
  ok  비밀번호로도 그대로 로그인된다
== 33d. 회사 화면에서 취소하면 로그인 화면으로 돌아온다
  ok  취소 뒤 화면 → signin?error=social
== 33e. 카카오(OIDC)와 네이버(사용자 정보 API)도 같은 흐름이다. 사용자 id 가 같아도 회사가 다르면 다른 사람이다
  ok  kakao 로그인 뒤 화면 → /social-signup
  ok  코드 요청 (kakao_1798040918_27121@example.com) → 202
  ok  맞는 코드 → 200
  ok  가입 → 200
  ok  다시 오면 가입 화면으로 가지 않는다 → no
  ok  로그인됐다 → 200
  ok  naver 로그인 뒤 화면 → /social-signup
  ok  코드 요청 (naver_1798040918_27121@example.com) → 202
  ok  맞는 코드 → 200
  ok  가입 → 200
  ok  다시 오면 가입 화면으로 가지 않는다 → no
  ok  로그인됐다 → 200
PASS: 시나리오 33 (소셜 로그인)
```

정지된 회원, 코드를 받는 사이 이메일이 가입된 경우 등은 auth-service 테스트
(`SocialLoginServiceTest`·`SocialLoginIntegrationTest`)가 본다.
