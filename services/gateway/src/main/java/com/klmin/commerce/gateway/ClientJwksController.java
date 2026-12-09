package com.klmin.commerce.gateway;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Gateway 의 클라이언트 인증 공개키 (private_key_jwt, ADR 0033). auth-service 가 등록된 클라이언트의 {@code jwk-set-url} 로
 * 내부 주소에서 읽어 client_assertion 을 검증한다. 공개키라 인증 없이 연다. 앞단(Caddy·edge)은 이 경로를 Gateway 로 넘기지 않는다
 */
@RestController
class ClientJwksController {

    static final String PATH = "/bff/jwks";

    private final Map<String, Object> jwks;

    ClientJwksController(ClientKeyConfig.ClientKeys keys) {
        // toJSONObject() 는 공개키만 내보낸다 (publicKeys 에는 원래 개인키가 없다)
        this.jwks = keys.publicKeys().toJSONObject(true);
    }

    @GetMapping(PATH)
    ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jwks);
    }
}
