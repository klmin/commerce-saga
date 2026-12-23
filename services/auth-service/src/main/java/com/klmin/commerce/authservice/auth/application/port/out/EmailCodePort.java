package com.klmin.commerce.authservice.auth.application.port.out;

import java.time.Duration;

/** 보낸 인증 코드 (Redis). 원문이 아니라 해시만 둔다. 키 하나에 코드 하나, 새로 보내면 앞 코드는 무효다 */
public interface EmailCodePort {

    void save(String key, String codeHash, Duration ttl);

    /**
     * 맞으면 지우고 true(한 번만 쓴다). 틀리면 횟수를 세고 {@code maxTries} 번째 틀림에서 코드를 지운다.
     * 비교와 횟수·삭제는 원자적이다(동시에 여러 번 넣어 횟수를 넘기지 못하게)
     */
    boolean consume(String key, String codeHash, int maxTries);
}
