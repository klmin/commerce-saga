package com.klmin.commerce.authservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;
import io.lettuce.core.resource.Transports;
import io.netty.channel.EventLoopGroup;
import io.netty.resolver.AddressResolver;
import io.netty.resolver.dns.DnsAddressResolverGroup;
import io.netty.resolver.dns.SingletonDnsServerAddressStreamProvider;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RedisReconnectConfigTest {

    @Test
    void 다시_붙는_대기는_상한을_넘지_않는다() {
        DefaultClientResources.Builder builder = DefaultClientResources.builder();
        new RedisReconnectConfig().redisReconnectDelay(Duration.ofSeconds(1)).customize(builder);
        ClientResources resources = builder.build();
        try {
            // 기본값이면 16번째 시도 앞에서 30초를 기다린다
            assertThat(resources.reconnectDelay().createDelay(1)).isLessThanOrEqualTo(Duration.ofMillis(1));
            assertThat(resources.reconnectDelay().createDelay(16)).isEqualTo(Duration.ofSeconds(1));
            assertThat(resources.reconnectDelay().createDelay(100)).isEqualTo(Duration.ofSeconds(1));
        } finally {
            resources.shutdown();
        }
    }

    @Test
    void Redis_의_IP_가_바뀌면_DNS_의_TTL_을_기다리지_않고_새_주소로_찾는다() throws Exception {
        // Docker 내장 DNS 처럼 TTL 600초로 답한다. 실제로 묻기 때문에 DNS 채널이 이벤트 루프(epoll 등)와 맞지 않아도 실패한다
        AtomicInteger lastOctet = new AtomicInteger(2);
        ClientResources resources = DefaultClientResources.create();
        try (DatagramSocket dns = new DatagramSocket(0, InetAddress.getLoopbackAddress());
                DnsAddressResolverGroup resolvers =
                        new DnsAddressResolverGroup(RedisReconnectConfig.dnsResolver(Duration.ofSeconds(1))
                                .nameServerProvider(new SingletonDnsServerAddressStreamProvider(
                                        (InetSocketAddress) dns.getLocalSocketAddress())))) {
            Thread.ofVirtual().start(() -> answer(dns, lastOctet));
            EventLoopGroup eventLoops = resources.eventLoopGroupProvider().allocate(Transports.eventLoopGroupClass());
            AddressResolver<InetSocketAddress> resolver = resolvers.getResolver(eventLoops.next());

            assertThat(resolve(resolver)).isEqualTo("172.20.0.2");
            lastOctet.set(6);

            await().atMost(Duration.ofSeconds(5))
                    .untilAsserted(() -> assertThat(resolve(resolver)).isEqualTo("172.20.0.6"));
        } finally {
            resources.shutdown();
        }
    }

    private static String resolve(AddressResolver<InetSocketAddress> resolver) throws Exception {
        return resolver.resolve(InetSocketAddress.createUnresolved("redis.test", 6379))
                .get(10, TimeUnit.SECONDS)
                .getAddress()
                .getHostAddress();
    }

    /** A 질문에는 172.20.0.x (TTL 600초), 다른 질문(AAAA)에는 빈 답 */
    private static void answer(DatagramSocket dns, AtomicInteger lastOctet) {
        try {
            while (true) {
                DatagramPacket query = new DatagramPacket(new byte[512], 512);
                dns.receive(query);
                int nameEnd = 12;
                while (query.getData()[nameEnd] != 0) {
                    nameEnd += query.getData()[nameEnd] + 1;
                }
                boolean ipv4 = query.getData()[nameEnd + 2] == 1;
                ByteBuffer reply = ByteBuffer.allocate(512)
                        .putShort(ByteBuffer.wrap(query.getData()).getShort())
                        .putShort((short) 0x8180)
                        .putShort((short) 1)
                        .putShort((short) (ipv4 ? 1 : 0))
                        .putInt(0)
                        .put(query.getData(), 12, nameEnd + 5 - 12);
                if (ipv4) {
                    reply.putShort((short) 0xC00C)
                            .putShort((short) 1)
                            .putShort((short) 1)
                            .putInt(600)
                            .putShort((short) 4)
                            .put(new byte[] {(byte) 172, 20, 0, lastOctet.byteValue()});
                }
                dns.send(new DatagramPacket(reply.array(), reply.position(), query.getSocketAddress()));
            }
        } catch (IOException closed) {
            // 테스트가 끝나 소켓을 닫았다
        }
    }
}
