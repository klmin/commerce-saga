# 시나리오 31. 가입할 때 이메일 인증 (후속 30, 44-1a)

가입하려면 이메일로 받은 6자리 코드가 있어야 한다([ADR 0044](../adr/0044-social-login-email-verification.md) 3절). 로컬·CI 의 메일은
개발용 메일함 Mailpit 이 받아 밖으로 나가지 않는다. 스크립트는 Mailpit API 로 코드를 읽고, 사람은 http://localhost:8025 에서 본다.

| | 확인하는 것 |
|---|---|
| 31a 코드 받기 | `POST /account/email-codes` → 202, 메일함에 6자리 코드. 바로 다시 요청하면 429 + `Retry-After` |
| 31b 코드로 가입 | 틀린 코드와 다른 이메일에 넣은 코드는 `register?error=code`. 맞는 코드면 가입되고 그 아이디로 로그인된다 |
| 31c 한 번만 | 이미 쓴 코드로 다시 가입하면 거절 |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
./gradlew :services:auth-service:bootRun
bash scripts/smoke-email-verification.sh
```

## 결과

2026-12-23 로컬에서 31a~31c 모두 통과.

```
== 31a. 코드를 메일로 받는다. 바로 다시 보내지는 못한다
  ok  코드 요청 (mail_1798032984_26692@example.com) → 202
  ok  메일함에 6자리 코드 도착
  ok  바로 다시 요청 → 429
  ok  Retry-After 있음
== 31b. 틀린 코드·다른 이메일은 거절, 맞는 코드면 가입된다
  ok  틀린 코드 → code
  ok  다른 이메일에 같은 코드 → code
  ok  맞는 코드 → ok
  ok  가입한 아이디로 로그인
== 31c. 쓴 코드는 다시 쓸 수 없다
  ok  같은 코드로 다시 가입 → code
PASS: 시나리오 31 (가입 이메일 인증)
```

코드 만료(10분), 다섯 번 틀리면 폐기, 한 시간 횟수 제한, 메일 발송 실패 뒤 바로 다시 보내기, 이미 가입된 이메일은 코드를 맞힌 뒤에만 알리는 것은
auth-service 테스트(`EmailVerificationServiceTest`·`EmailVerificationIntegrationTest`·`AuthServiceTest`)가 본다.
