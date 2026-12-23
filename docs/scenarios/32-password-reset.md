# 시나리오 32. 비밀번호 재설정 (후속 30, 44-1b)

가입할 때 인증한 이메일로 6자리 코드를 받아 새 비밀번호를 정한다([ADR 0044](../adr/0044-social-login-email-verification.md) 6절).
로컬·CI 의 메일은 Mailpit 이 받는다(http://localhost:8025).

| | 확인하는 것 |
|---|---|
| 32a 코드 받기 | 가입한 이메일이든 아니든 `POST /account/password-resets/codes` → 202. 코드는 가입한 메일함에만 가고, 아닌 곳에는 계정이 없다는 안내만 간다 |
| 32b 거절 | 틀린 코드와 8자보다 짧은 비밀번호는 400. 짧은 비밀번호로는 코드가 쓰이지 않고, 로그인해 둔 기기도 그대로다 |
| 32c 변경 | 맞는 코드면 204. 로그인해 둔 기기는 401, 옛 비밀번호는 로그인 실패, 새 비밀번호는 성공. 쓴 코드는 다시 쓸 수 없다 |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
./gradlew :services:auth-service:bootRun
bash scripts/smoke-password-reset.sh
```

## 결과

2026-12-23 로컬에서 32a~32c 모두 통과.

```
== 32a. 가입한 이메일이든 아니든 답은 같다. 코드는 가입한 메일함에만 간다
  ok  가입한 이메일 → 202
  ok  메일함에 6자리 코드 도착
  ok  가입되지 않은 이메일 → 202
  ok  그 메일함의 코드 → 
== 32b. 틀린 코드·짧은 비밀번호로는 바뀌지 않는다
  ok  틀린 코드 → 400
  ok  짧은 비밀번호 → 400
  ok  로그인해 둔 기기는 그대로 → 200
== 32c. 맞는 코드면 바뀌고, 로그인해 둔 기기가 모두 끝난다
  ok  맞는 코드 → 204
  ok  로그인해 둔 기기 → 401
  ok  옛 비밀번호로 로그인 → no
  ok  새 비밀번호로 로그인 → yes
  ok  쓴 코드로 다시 → 400
PASS: 시나리오 32 (비밀번호 재설정)
```

로그인으로 잠긴 뒤 재설정하면 바로 로그인되는 것, 가입용 코드로는 재설정할 수 없는 것, 로그인한 바로 그 브라우저에서 바꾸는 것은
auth-service 테스트(`PasswordResetServiceTest`·`EmailVerificationIntegrationTest`)가 본다.
