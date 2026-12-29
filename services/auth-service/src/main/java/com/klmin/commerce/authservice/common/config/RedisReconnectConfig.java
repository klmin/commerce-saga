package com.klmin.commerce.authservice.common.config;

import io.lettuce.core.resource.Delay;
import io.netty.channel.socket.nio.NioDatagramChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.resolver.dns.DnsAddressResolverGroup;
import io.netty.resolver.dns.DnsNameResolverBuilder;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redis 가 돌아오면 바로 다시 붙는다 (ADR 0036, 시나리오 27).
 * <p>
 * Lettuce 는 끊긴 연결을 1ms 부터 두 배씩, 최대 30초 기다리며 다시 붙는다. 연결 시도마다 {@code connect-timeout}(2초)이 더해져
 * Redis 가 수십 초 멈추면 대기가 몇 초~30초로 늘고, Redis 가 돌아와도 그동안 이 서비스만 503 을 낸다. 실제로 Gateway 는 다시 붙었는데
 * auth-service 는 몇 초 더 503 이라 그 사이의 토큰 갱신이 실패한 적이 있다. 상한을 짧게 두면 늦어도 그만큼 뒤에 다시 붙는다.
 * Redis 하나에 붙는 인스턴스가 몇 개뿐이라 자주 시도해도 부담이 없다
 * <p>
 * 다시 붙을 때 Redis 주소도 새로 묻는다. Lettuce 는 DNS 응답의 TTL 만큼 주소를 기억하는데 Docker 내장 DNS 는 600초라,
 * Redis 컨테이너를 새로 만들어 IP 가 바뀌면 최대 10분 동안 사라진 주소로 붙으려 했다(2026-12-29 운영 로그인 장애).
 * JDK 설정({@code sun.net.inetaddr.ttl})은 이 조회에 쓰이지 않는다
 */
@Configuration(proxyBeanMethods = false)
class RedisReconnectConfig {

    @Bean
    ClientResourcesBuilderCustomizer redisReconnectDelay(@Value("${REDIS_RECONNECT_MAX_DELAY:1s}") Duration maxDelay) {
        return builder -> builder.reconnectDelay(reconnectDelay(maxDelay));
    }

    @Bean
    ClientResourcesBuilderCustomizer redisDnsCache(@Value("${REDIS_DNS_CACHE_MAX_TTL:2s}") Duration maxTtl) {
        DnsNameResolverBuilder resolver = new DnsNameResolverBuilder()
                .datagramChannelType(NioDatagramChannel.class)
                .socketChannelType(NioSocketChannel.class)
                .ttl(0, Math.toIntExact(maxTtl.toSeconds()))
                .negativeTtl(0);
        return builder -> builder.addressResolverGroup(new DnsAddressResolverGroup(resolver));
    }

    static Delay reconnectDelay(Duration maxDelay) {
        return Delay.exponential(Duration.ZERO, maxDelay, 2, TimeUnit.MILLISECONDS);
    }
}
