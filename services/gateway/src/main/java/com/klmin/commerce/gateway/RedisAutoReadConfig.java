package com.klmin.commerce.gateway;

import io.lettuce.core.resource.NettyCustomizer;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redis 연결의 소켓 읽기가 꺼진 채로 남지 않게 한다 (ADR 0036, Lettuce 버그 redis/lettuce#3982).
 * <p>
 * Lettuce 의 리액티브 명령은 응답이 여러 번에 나눠 오고 구독자가 아직 가져가지 않은 값이 있으면 소켓 읽기({@code autoRead})를 끈다.
 * 끄는 이벤트 루프와 값을 가져가는 요청 스레드가 겹치면, 요청 스레드는 "아직 켜져 있다"고 보고 지나가고 이벤트 루프는 그 뒤에 꺼서
 * 다시 켤 쪽이 없다. 세션을 읽는 {@code HGETALL} 이 명령 타임아웃(2초)까지 멈추고 503 이 되며, 연결 하나를 같이 쓰는 다른 요청도
 * 그동안 멈춘다. Redis 는 멀쩡하다.
 * <p>
 * 읽기를 끄는 곳은 이벤트 루프의 디코딩뿐이고 그 뒤에는 늘 {@code channelReadComplete} 가 오므로 거기서 다시 켠다.
 * 대신 역압이 없어져 구독자가 늦으면 응답이 메모리에 쌓이는데, Gateway 가 읽는 것은 세션·토큰 버킷처럼 작은 값뿐이다.
 * Lettuce 가 고치면 지운다
 */
@Configuration(proxyBeanMethods = false)
class RedisAutoReadConfig {

    @Bean
    ClientResourcesBuilderCustomizer redisAutoRead() {
        return builder -> builder.nettyCustomizer(new NettyCustomizer() {
            @Override
            public void afterChannelInitialized(Channel channel) {
                channel.pipeline().addLast(new KeepReading());
            }
        });
    }

    private static final class KeepReading extends ChannelInboundHandlerAdapter {

        @Override
        public void channelReadComplete(ChannelHandlerContext ctx) {
            if (!ctx.channel().config().isAutoRead()) {
                ctx.channel().config().setAutoRead(true);
            }
            ctx.fireChannelReadComplete();
        }
    }
}
