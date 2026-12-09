# ADR 0033. Gateway 클라이언트 인증을 공유 시크릿에서 private_key_jwt 로

- 상태: 채택 (2026-12-09, 후속 21-1)
- 날짜: 2026-12-09
- 대체: [ADR 0017](0017-auth-sas-gateway-bff-spa.md) 결정 4 "클라이언트 시크릿", [인증 재구성 설계](../auth-sas-bff-design.md) 6절의 시크릿 부분

## 배경

Gateway(BFF)는 SAS 의 confidential 클라이언트(`gateway-web`·`gateway-admin`)다. 인가 코드 교환과 refresh 때 토큰 엔드포인트에
클라이언트 인증을 한다. 지금까지는 `client_secret_basic` 이었다.

- **두 앱이 같은 비밀값을 나눠 가진다.** auth-service 는 해시를 DB 에, Gateway 는 원문을 들고 있어야 한다. compose 는 init 컨테이너가
  공유 볼륨에, k8s 는 hook Job 이 Secret 하나에 만들어 둘 다 읽는다. 한쪽이 새는 것만으로 다른 쪽이 흉내 내어진다
- **바꾸려면 두 앱을 함께 다시 띄워야 한다.** 한쪽만 바뀐 동안 토큰 교환이 `invalid_client` 로 실패한다(설계 문서 12절 한계,
  시나리오 19e). 롤링 배포 중에는 옛 Gateway 와 새 auth-service 가 섞여 그 순간이 생긴다
- 요청마다 비밀값 원문이 네트워크로 간다(Basic 헤더, 내부 망이라도)

## 결정

### 1. Gateway 가 자기 키로 서명한 client_assertion 으로 인증한다 (RFC 7523, OIDC `private_key_jwt`)

- Gateway 는 RSA 키 하나(두 클라이언트 공용, Gateway 라는 한 주체)를 갖고, 토큰 요청마다 `client_assertion`(JWT: `iss`=`sub`=client-id,
  `aud`=SAS issuer, `jti`, `exp` 1분)을 RS256 으로 서명해 붙인다. 시크릿은 보내지 않는다
- `aud` 는 **SAS 의 공개 issuer**(`AUTH_ISSUER`)로 바꾼다. Spring 의 기본값은 요청을 보내는 토큰 주소인데, Gateway 는 내부 주소
  (`http://auth-service:8086/oauth2/token`)로 보내고 SAS 는 자기 issuer 기준 값(issuer, issuer + 토큰·introspection·revocation·PAR 경로)만
  받는다. auth-service 는 issuer 를 설정으로 고정해 두어(`AuthorizationServerSettings.issuer`) 요청 Host 와 상관없이 같은 값이다
- 공개키는 Gateway 가 `GET /bff/jwks` 로 내보낸다(인증 없음, 공개키만). 앞단(Caddy·Envoy edge)은 이 경로를 Gateway 로 넘기지 않아
  밖에서는 보이지 않는다. auth-service 는 내부 주소로 읽는다(`GATEWAY_CLIENT_JWKS_URL`, compose·k8s 는 `http://gateway:8000/bff/jwks`)
- auth-service 는 두 클라이언트를 `private_key_jwt` 하나로 등록한다(`jwk-set-url`, 서명 알고리즘 RS256). 시크릿 해시는 없다.
  예전 방식으로 저장된 행은 시작할 때 맞추면서 시크릿 해시를 지운다(`RegisteredClientSync`). `client_secret_basic` 은 더 받지 않는다

### 2. 키를 고르는 순서는 auth-service 서명 키(ADR 0008)와 같다

1. 주입받은 키: `GATEWAY_CLIENT_PRIVATE_KEY_LOCATION`(PKCS#8 PEM) + `GATEWAY_CLIENT_KEY_ID`. k8s 는 Secret `gateway-client-key`
   (`private.pem`, `kid`)를 Gateway 에만 마운트한다. 서명 키 Secret 을 만드는 hook Job 이 없을 때만 한 번 만든다(Argo CD 가 관리하지 않음)
2. 로컬 개발용 키 파일 `GATEWAY_CLIENT_DEV_KEY_FILE`: 있으면 쓰고 없으면 만든다(임시 파일 + 하드 링크라 둘이 동시에 처음 떠도 하나만
   남는다). kid 는 공개키 지문. compose 는 볼륨 `gateway-client-key` 라 EC2 롤링 중 Gateway 둘이 같은 키를 쓴다
3. 둘 다 없으면 **기동 실패.** auth-service 와 달리 띄울 때마다 만드는 임시 키는 쓰지 않는다. Gateway 가 여럿이면 auth-service 가
   JWKS 를 어느 Pod 에서 읽을지 몰라, Pod 마다 키가 다르면 검증이 맞다 틀렸다 한다

### 3. 키 교체

auth-service 는 모르는 `kid` 의 assertion 을 받으면 JWKS 를 다시 읽는다(Nimbus 원격 JWKS 캐시: 모르는 kid 면 다시 받되 너무 잦으면
막는다). 그래서 **auth-service 는 다시 띄우지 않는다.** 다만 JWKS 요청은 Gateway Service 를 거쳐 아무 Pod 로나 가므로, 롤링 중 옛 Pod 와
새 Pod 가 섞여 있을 때 서명한 키와 읽은 JWKS 의 키가 어긋나지 않게 두 번에 나눠 바꾼다.
`gateway.bff.client-key.published-keys`(서명하지 않고 JWKS 에만 함께 내보낼 공개키)를 쓴다.

1. 새 키를 만들고 **공개키만** `published-keys` 에 넣어 배포한다. 서명은 여전히 옛 키다. 다 바뀌면 모든 Pod 의 JWKS 에 두 키가 있다
2. 새 키를 서명 키(Secret)로, 옛 공개키를 `published-keys` 로 바꿔 배포한다. 새 Pod 가 새 키로 서명해도 옛 Pod 의 JWKS 에 이미
   새 키가 있고, 옛 Pod 가 옛 키로 서명해도 새 Pod 의 JWKS 에 옛 키가 있다
3. 다음 배포에서 옛 공개키를 뺀다

Secret 을 지워 새로 만드는 식으로 한 번에 바꾸면 롤링 동안(옛 Pod 가 내려갈 때까지) 토큰 교환·갱신 일부가 `invalid_client` 로 실패한다.
갱신이 실패한 세션은 다시 로그인해야 한다. 키가 새어 급히 바꿀 때만 그렇게 한다.
auth-service 서명 키의 `retired-keys`(ADR 0008)는 검증하는 쪽(서비스)이 옛 토큰을 받아 주는 용도라 2단계만 있으면 되지만, 여기는
검증하는 쪽(auth-service)이 매번 서명하는 쪽(Gateway)에서 키를 읽어 1단계가 더 필요하다

## 대안

- **시크릿 그대로 + 외부 비밀 저장소에서 교체 자동화**: 공유와 동시 재시작 문제는 남는다
- **`client_secret_jwt`(시크릿으로 HMAC 서명)**: 원문은 안 보내지만 여전히 같은 비밀값을 둘이 나눠 갖는다
- **mTLS 클라이언트 인증(`tls_client_auth`)**: 인증서 발급·갱신(사설 CA)과 앞단 TLS 종료 구성이 커진다. 포트폴리오 범위를 넘는다
- **공개키를 auth-service 설정에 직접 넣기(JWKS URL 대신)**: 키를 바꿀 때 auth-service 설정도 같이 바꿔 다시 띄워야 한다. JWKS URL 이면
  Gateway 만 바꾸면 된다
- **두 단계로 옮기기(한동안 두 방식 모두 받기)**: 배포가 돌고 있으면 auth-service 가 먼저 바뀌는 순간 옛 Gateway 가 실패한다. 지금은
  띄워 둔 환경이 없어 한 번에 바꾼다. 돌고 있는 환경이면 auth-service 가 `client_secret_basic` 과 `private_key_jwt` 를 함께 받게 한 배포를
  먼저 하고, Gateway 를 바꾼 뒤 시크릿을 지운다

## 결과

- auth-service 는 Gateway 의 비밀을 하나도 갖지 않는다. 새는 곳이 Gateway 키 하나로 줄고, 그 키는 Gateway Pod 에만 마운트된다
- 키 교체는 Gateway 재시작만으로 된다(설계 문서 12절의 "시크릿 교체 때 두 앱 재시작" 한계가 없어진다)
- 토큰 요청마다 auth-service 가 Gateway 를 부를 수 있다(캐시가 없거나 모르는 kid 일 때). auth-service → Gateway 내부 호출이 막히면 로그인·
  갱신이 `invalid_client` 로 실패한다. 네트워크 정책을 두게 되면 이 방향을 열어야 한다
- 확인: `GatewayBffTest`(토큰 요청에 Basic 이 없고 client_assertion 이 `/bff/jwks` 키로 검증되며 `aud` = issuer),
  `OAuthFlowIntegrationTest`(Gateway 키가 아닌 키·시크릿·`aud` 가 내부 주소면 401), `RegisteredClientSyncTest`(예전 시크릿 행을 바꾼다).
  compose CI 의 로그인 스모크(`scripts/smoke-bff-login.sh`)가 실제 컨테이너끼리 토큰 교환을 확인한다
