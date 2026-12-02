package com.klmin.commerce.gateway;

import com.sun.net.httpserver.HttpServer;
import io.netty.resolver.AbstractAddressResolver;
import io.netty.resolver.AddressResolver;
import io.netty.resolver.AddressResolverGroup;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.Promise;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.netty.http.client.HttpClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 서비스 이름 하나가 주소 여럿으로 풀릴 때(EC2 compose 롤링 중: 옛 컨테이너 + 아직 포트를 안 연 새 컨테이너),
 * Gateway 의 HttpClient(Reactor Netty)는 연결이 거절된 주소를 건너 다음 주소로 붙는다.
 * deploy/ec2/deploy.sh 의 롤링과 DnsCacheConfig 가 이 동작에 기댄다
 */
class UpstreamAddressFailoverTest {

    private HttpServer upstream;

    @AfterEach
    void stop() {
        if (upstream != null) {
            upstream.stop(0);
        }
    }

    @Test
    void 연결이_거절된_주소를_건너_다음_주소로_보낸다() throws IOException {
        upstream = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        upstream.createContext("/", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        upstream.start();

        InetSocketAddress closed = new InetSocketAddress(InetAddress.getLoopbackAddress(), closedPort());
        InetSocketAddress open = new InetSocketAddress(InetAddress.getLoopbackAddress(), upstream.getAddress().getPort());

        String body = HttpClient.create()
                .resolver(new FixedAddresses(List.of(closed, open)))
                .get()
                .uri("http://product-service/products")
                .responseContent()
                .aggregate()
                .asString()
                .block(Duration.ofSeconds(10));

        assertThat(body).isEqualTo("ok");
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    /** 어떤 이름이든 주어진 주소 목록(순서 그대로)으로 푼다 */
    private static final class FixedAddresses extends AddressResolverGroup<InetSocketAddress> {

        private final List<InetSocketAddress> addresses;

        FixedAddresses(List<InetSocketAddress> addresses) {
            this.addresses = addresses;
        }

        @Override
        protected AddressResolver<InetSocketAddress> newResolver(EventExecutor executor) {
            return new AbstractAddressResolver<>(executor) {
                @Override
                protected boolean doIsResolved(InetSocketAddress address) {
                    return !address.isUnresolved();
                }

                @Override
                protected void doResolve(InetSocketAddress unresolved, Promise<InetSocketAddress> promise) {
                    promise.setSuccess(addresses.getFirst());
                }

                @Override
                protected void doResolveAll(InetSocketAddress unresolved, Promise<List<InetSocketAddress>> promise) {
                    promise.setSuccess(addresses);
                }
            };
        }
    }
}
