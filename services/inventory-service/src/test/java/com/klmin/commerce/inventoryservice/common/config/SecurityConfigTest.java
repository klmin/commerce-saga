package com.klmin.commerce.inventoryservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.oauth2.jwt.Jwt;

class SecurityConfigTest {

    private static Jwt token(String subject) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").claim("roles", "USER");
        return (subject == null ? builder : builder.subject(subject)).build();
    }

    @Test
    void subjectMustBeCanonicalUuid() {
        assertThat(SecurityConfig.validateSubject(token("01900000-0000-7000-8001-000000000001"))
                        .hasErrors())
                .isFalse();

        assertThat(SecurityConfig.validateSubject(token("7")).hasErrors()).isTrue();
        assertThat(SecurityConfig.validateSubject(token("not-a-uuid")).hasErrors())
                .isTrue();
        assertThat(SecurityConfig.validateSubject(token("1-0-0-0-1")).hasErrors())
                .isTrue();
        assertThat(SecurityConfig.validateSubject(token("01900000-0000-7000-8001-00000000000A"))
                        .hasErrors())
                .isTrue();
        assertThat(SecurityConfig.validateSubject(token(null)).hasErrors()).isTrue();
    }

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
