package com.klmin.commerce.searchservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class SecurityConfigTest {

    /** 다른 서비스(같은 SSO)의 토큰이 통하지 않게 하는 설정이 빠지지 않는지 (ADR 0069). 실제로 거절하는지는 order-service·gateway 가 본다 */
    @Test
    void 쇼핑몰_클라이언트에_나간_토큰만_받는다() throws IOException {
        PropertySource<?> settings = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .getFirst();
        assertThat(settings.getProperty("spring.security.oauth2.resourceserver.jwt.audiences"))
                .hasToString("gateway-web,gateway-admin,scripts");
    }
}
