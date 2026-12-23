package com.klmin.commerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.lettuce.core.KeyValue;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.reactive.RedisReactiveCommands;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscription;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.BaseSubscriber;

@Testcontainers(disabledWithoutDocker = true)
class RedisAutoReadConfigTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.4-alpine")).withExposedPorts(6379);

    @Test
    void 나눠_온_응답을_구독자가_다_가져가지_않아도_같은_연결의_다음_명령은_멈추지_않는다() throws Exception {
        DefaultClientResources.Builder builder = DefaultClientResources.builder();
        new RedisAutoReadConfig().redisAutoRead().customize(builder);
        ClientResources resources = builder.build();
        RedisClient client = RedisClient.create(resources, RedisURI.create(REDIS.getHost(), REDIS.getMappedPort(6379)));
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            // 소켓을 여러 번 읽어야 하는 크기(약 2MB)
            int fields = 200;
            Map<String, String> hash =
                    IntStream.range(0, fields).boxed().collect(Collectors.toMap(i -> "f" + i, i -> "v".repeat(10_000)));
            connection.sync().hset("large", hash);

            // 하나만 가져가 값이 남으면 Lettuce 가 읽기를 끈다. 경쟁에 진 때와 같은 상태를 늘 만든다
            CountDownLatch first = new CountDownLatch(1);
            CompletableFuture<Integer> received = new CompletableFuture<>();
            BaseSubscriber<KeyValue<String, String>> slow = new BaseSubscriber<>() {
                private int count;

                @Override
                protected void hookOnSubscribe(Subscription subscription) {
                    request(1);
                }

                @Override
                protected void hookOnNext(KeyValue<String, String> value) {
                    count++;
                    first.countDown();
                }

                @Override
                protected void hookOnComplete() {
                    received.complete(count);
                }

                @Override
                protected void hookOnError(Throwable error) {
                    received.completeExceptionally(error);
                }
            };
            connection
                    .commands(RedisReactiveCommands.factory())
                    .hgetall("large")
                    .subscribe(slow);
            assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(connection.async().ping().toCompletableFuture())
                    .succeedsWithin(Duration.ofSeconds(5))
                    .isEqualTo("PONG");
            // 늦게 가져가도 값은 빠지지 않는다
            slow.requestUnbounded();
            assertThat(received).succeedsWithin(Duration.ofSeconds(5)).isEqualTo(fields);
        } finally {
            client.shutdown();
            resources.shutdown();
        }
    }
}
