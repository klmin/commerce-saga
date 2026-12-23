package com.klmin.commerce.authservice.auth.adapter.out.mail;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;

/** SES 클라이언트. 키를 두지 않고 기본 자격 증명(EC2 인스턴스 역할)을 쓴다 */
@Configuration
@ConditionalOnProperty(name = "auth.mail.sender", havingValue = "ses")
class SesClientConfig {

    @Bean
    SesV2Client sesClient(MailProperties properties) {
        return SesV2Client.builder()
                .region(Region.of(properties.sesRegion()))
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(3))
                        .socketTimeout(Duration.ofSeconds(5)))
                // 재시도까지 합친 상한. 가입 화면이 기다린다
                .overrideConfiguration(override -> override.apiCallTimeout(Duration.ofSeconds(10)))
                .build();
    }
}
