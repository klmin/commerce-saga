# 시나리오 26. 로그인 잠금을 아이디 + 클라이언트 IP 로: 남이 내 계정을 잠그지 못한다 (후속 20)

로그인 실패를 아이디 + 클라이언트 IP(5번)와 아이디 전체(30번)로 나눠 센다([ADR 0032](../adr/0032-login-lock-per-client.md)).
남이 다른 IP 에서 틀려도 내 로그인은 그대로이고, 여러 IP 로 나눈 대입은 아이디 전체 문턱에서 막힌다.

| | 확인하는 것 |
|---|---|
| 26a 남의 IP | 다른 IP 에서 5번 틀리면 그 IP 에서는 맞는 비밀번호도 `locked`, 내 IP 에서는 로그인된다 |
| 26b 나눈 대입 | IP 마다 문턱 아래로 나눠 틀려도 아이디 전체 문턱을 넘으면 모든 IP 에서 잠기고, 창(15분)이 지나면 풀린다 |
| 26c 성공 | 성공은 그 IP 의 실패만 지우고 아이디 전체 횟수는 남긴다(사용자의 성공이 공격 시도를 지우지 않는다) |
| 26d 클라이언트 IP | 믿지 않는 연결의 `X-Forwarded-For` 는 보지 않는다. 믿는 앞단이면 오른쪽부터 믿는 앞단을 건너뛴 첫 주소(EC2 ALB → Caddy 두 겹). forwarded 필터가 감싼 요청이어도 원래 연결 주소·헤더로 판단 |

## 재현·근거

| | 어디서 | 무엇을 |
|---|---|---|
| 26a | `services/auth-service` `OAuthFlowIntegrationTest` (Postgres + Redis, CI) | 실제 SAS 로그인 폼: 앞단(127.0.0.1)이 `X-Forwarded-For: 198.51.100.7` 을 붙인 요청 5번 틀림 → 그 IP 는 `/signin?error=locked`, `198.51.100.7, 203.0.113.1`(맨 오른쪽이 클라이언트)은 로그인. 기존 "다섯 번이면 잠김"도 그대로 |
| 26a·26b·26c | `AuthServiceTest` | 인메모리 실패 저장소로 IP 별 잠금, 여러 IP 합산 잠금과 창 뒤 풀림, 성공 뒤에도 남는 아이디 전체 횟수 |
| 26d | `ClientIpResolverTest` | 믿지 않는 연결, 믿는 앞단의 맨 오른쪽, 두 겹 앞단(오른쪽부터 건너뜀), 중간의 주소 아닌 값, 모두 믿는 대역, 여러 줄 헤더, IP 가 아닌 값, 감싼 요청, IPv6 루프백, 잘못된 대역 설정 |

설정: `auth.policy.login-max-failures`(5), `auth.policy.account-max-failures`(30), `auth.policy.login-lock`(15m),
`auth.trusted-proxies`(compose: docker 사설 대역, k8s: Envoy Pod 대역).
