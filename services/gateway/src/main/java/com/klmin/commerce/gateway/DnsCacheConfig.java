package com.klmin.commerce.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 뒤 서비스 주소(DNS)를 짧게만 기억한다.
 * <p>
 * Gateway 가 서비스로 보내는 HttpClient(Reactor Netty)는 DNS 응답의 TTL 만큼 주소를 캐시한다. compose(EC2 배포)의
 * Docker 내장 DNS 는 TTL 을 600초로 주므로, 서비스 컨테이너를 바꾸면(deploy/ec2/deploy.sh 의 롤링) Gateway 가
 * 최대 10분 동안 사라진 컨테이너 주소로 보낼 수 있다. 캐시를 몇 초로 줄여 새 컨테이너로 바로 넘어가게 한다.
 * k8s 에서는 Service 주소가 바뀌지 않아 영향이 없다(조회만 조금 잦아진다)
 */
@Configuration(proxyBeanMethods = false)
class DnsCacheConfig {

    @Bean
    HttpClientCustomizer dnsCacheCustomizer(@Value("${gateway.dns-cache-max-ttl:2s}") Duration maxTtl) {
        return httpClient -> httpClient.resolver(spec -> spec
                .cacheMaxTimeToLive(maxTtl)
                .cacheNegativeTimeToLive(Duration.ZERO));
    }
}
