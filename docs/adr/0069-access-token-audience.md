# ADR 0069. 쇼핑몰 API 는 쇼핑몰 클라이언트에 나간 access token 만 받는다

- 상태: 채택
- 날짜: 2026-12-31
- 보완: [ADR 0008](0008-auth-self-issued-jwt.md), [ADR 0017](0017-auth-sas-gateway-bff-spa.md)

## 배경

auth-service 를 `klmin.dev` 의 여러 서비스가 함께 쓰는 로그인으로 넓힌다. 첫 번째는 차트라인(`chart.klmin.dev`)이고 저장소와 서버가 따로다.

Gateway 와 서비스는 access token 의 서명·만료·발급자만 봤다. 지금까지는 토큰을 받는 클라이언트가 모두 쇼핑몰 것이라 충분했다.
다른 서비스를 클라이언트로 등록하면 그 서비스에 나간 토큰도 발급자와 서명이 같고 `roles` 도 들어 있어, 그대로 쇼핑몰의 주문·관리자 API 에 쓸 수 있다.
그 서비스가 뚫리거나 토큰을 흘리면 쇼핑몰까지 열린다.

## 결정

Gateway 와 모든 서비스가 `aud` 를 확인한다. SAS 는 access token 의 `aud` 에 클라이언트 id 를 넣으므로 쇼핑몰 클라이언트 셋만 허용한다.

```yaml
spring.security.oauth2.resourceserver.jwt.audiences: gateway-web,gateway-admin,scripts
```

- Spring Boot 가 주는 설정이라 검증 코드를 만들지 않는다. 하나라도 맞으면 통과하고, 다르거나 `aud` 가 없으면 401 이다
- Gateway 만이 아니라 서비스도 본다. 서비스가 토큰을 다시 검증한다는 원칙(ADR 0008)과 같다
- 새 서비스를 등록할 때 이 목록을 건드리지 않으면 저절로 막힌다. 쇼핑몰 API 를 부르는 클라이언트를 더할 때만 넣는다
- 이미 나간 토큰에도 `aud` 가 있어 배포 중에 끊기는 로그인은 없다

## 검토한 다른 방법

| 방법 | 고르지 않은 이유 |
|---|---|
| 다른 서비스의 토큰에서 `roles` 만 뺀다 | 관리자 API 는 막히지만 로그인만 확인하는 주문·장바구니·쿠폰 API 는 열린다 |
| `aud` 를 `commerce-api` 같은 API 이름으로 바꾼다 | 클라이언트마다 `aud` 를 정하는 코드가 생기고, 배포 중 옛 토큰과 새 토큰을 함께 받아야 한다. API 묶음이 둘 이상이 되면 다시 본다 |
| Gateway 에서만 확인한다 | 서비스에 바로 닿는 길이 생기면 막지 못한다 |
