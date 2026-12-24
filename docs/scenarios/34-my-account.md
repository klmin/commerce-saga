# 시나리오 34. 내 계정 (후속 30, 44-4)

로그인한 회원이 닉네임을 바꾸고 소셜 로그인을 연결·해제한다([ADR 0044](../adr/0044-social-login-email-verification.md) 5절).
로컬·CI 는 세 회사 자리에 가짜 OIDC 서버(`mock-oidc`)를 둔다([시나리오 33](33-social-login.md)).

| | 확인하는 것 |
|---|---|
| 34a 내 정보 | 로그인하지 않으면 401. 닉네임은 앞뒤 공백을 지워 저장한다. 띄어 쓴 이름과 운영자로 보이는 이름은 400 |
| 34b 연결 | "연결"을 누르지 않고 온 소셜 로그인은 붙이지 않는다. 누르고 오면 지금 회원에 붙고, 그 소셜 계정으로 로그인하면 같은 회원이다 |
| 34c 남의 소셜 계정 | 다른 회원에 붙어 있으면 옮기지 않고 거절한다. 로그인한 회원도 바뀌지 않는다 |
| 34d 해제 | 해제한 소셜 계정으로 오면 모르는 계정이라 가입 화면으로 간다 |
| 34e 마지막 수단 | 비밀번호가 없는 회원의 하나뿐인 소셜 계정은 해제할 수 없다(409). 다른 회사를 연결하면 해제된다 |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
(set -a; . infra/mock-oidc.env; set +a; ./gradlew :services:auth-service:bootRun)
bash scripts/smoke-my-account.sh
```

화면은 `pnpm dev:auth` 를 함께 띄우고 http://localhost:5175/account/login 에서 본다.

## 결과

2026-12-23 로컬에서 34a~34e 모두 통과.

```
== 34a. 로그인한 사람만 자기 계정을 보고, 닉네임을 바꾼다
  ok  로그인하지 않았다 → 401
  ok  내 계정 → 200
  ok  아이디 → acc_1798042152_22056
  ok  이메일 → acc_1798042152_22056@example.com
  ok  닉네임 변경 → 200
  ok  다듬은 닉네임 → 푸른고래
  ok  띄어 쓴 닉네임 → 400
  ok  운영자로 보이는 닉네임 → 400
== 34b. 연결을 눌러야만 소셜 계정이 붙는다
  ok  누르지 않고 소셜 로그인 → /login
  ok  카카오 연결 시작 → 204
  ok  카카오 로그인 뒤 화면 → /my-account?linked=kakao
  ok  카카오로 로그인하면 같은 회원 → 200
  ok  아이디 → acc_1798042152_22056
== 34c. 다른 회원에 붙은 소셜 계정은 옮기지 않는다
  ok  카카오 연결 시작 → 204
  ok  카카오 로그인 뒤 화면 → /my-account?error=in-use
  ok  여전히 그 회원으로 로그인 → acb_1798042152_22056
== 34d. 해제하면 그 소셜 계정으로는 더 로그인되지 않는다
  ok  카카오 해제 → 204
  ok  카카오 로그인 뒤 화면 → /social-signup
== 34e. 소셜로만 가입한 회원은 하나뿐인 로그인 수단을 해제할 수 없다
  ok  코드 요청 → 202
  ok  맞는 코드 → 200
  ok  가입 → 200
  ok  구글 해제 → 409
  ok  네이버 연결 시작 → 204
  ok  네이버 로그인 뒤 화면 → /my-account?linked=naver
  ok  이제 구글 해제 → 204
PASS: 시나리오 34 (내 계정)
```

이메일 등록, 로그인 수단 둘을 동시에 해제할 때, 연결을 누른 회사와 다른 회사로 돌아올 때 등은 auth-service 테스트
(`AccountServiceTest`·`SocialLoginIntegrationTest`)가 본다.
