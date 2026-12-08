package com.klmin.commerce.authservice.common.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientIpResolverTest {

    private final ClientIpResolver resolver = new ClientIpResolver(List.of("10.0.0.0/8", "127.0.0.1", "::1"));

    @Test
    void 믿지_않는_연결이면_X_Forwarded_For_를_보지_않고_연결_주소다() {
        MockHttpServletRequest request = request("203.0.113.9", "198.51.100.7");

        assertThat(resolver.resolve(request)).isEqualTo("203.0.113.9");
    }

    @Test
    void 믿는_앞단이면_X_Forwarded_For_의_맨_오른쪽이다() {
        // 맨 왼쪽은 브라우저가 써 보낸 값(위조 가능), 맨 오른쪽이 앞단이 본 연결 주소
        MockHttpServletRequest request = request("10.1.2.3", "1.1.1.1, 198.51.100.7");

        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.7");
    }

    @Test
    void 앞단이_여러_겹이면_오른쪽부터_믿는_앞단을_건너뛴_첫_주소다() {
        // EC2: ALB(10.0.1.20) → Caddy(연결 주소) → auth-service. 맨 왼쪽은 위조한 값
        MockHttpServletRequest request = request("10.1.2.3", "1.1.1.1, 203.0.113.5, 10.0.1.20");

        assertThat(resolver.resolve(request)).isEqualTo("203.0.113.5");
    }

    @Test
    void 건너뛰다_IP_가_아닌_값을_만나면_그_오른쪽_앞단에서_멈춘다() {
        assertThat(resolver.resolve(request("10.1.2.3", "evil, 10.0.1.20"))).isEqualTo("10.0.1.20");
    }

    @Test
    void 모두_믿는_앞단이면_가장_왼쪽이다() {
        assertThat(resolver.resolve(request("10.1.2.3", "10.0.9.9, 10.0.1.20"))).isEqualTo("10.0.9.9");
    }

    @Test
    void 헤더가_여러_줄이면_마지막_줄의_맨_오른쪽이다() {
        MockHttpServletRequest request = request("10.1.2.3", "1.1.1.1");
        request.addHeader("X-Forwarded-For", "198.51.100.7");

        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.7");
    }

    @Test
    void 믿는_앞단인데_헤더가_없거나_IP_가_아니면_연결_주소다() {
        assertThat(resolver.resolve(request("10.1.2.3", null))).isEqualTo("10.1.2.3");
        assertThat(resolver.resolve(request("10.1.2.3", "evil.example.com"))).isEqualTo("10.1.2.3");
    }

    @Test
    void 감싼_요청이면_감싸기_전_원래_연결_주소와_헤더를_읽는다() {
        // forwarded 필터처럼 연결 주소를 X-Forwarded-For 맨 왼쪽(위조 가능)으로 바꾸고 헤더를 숨긴 래퍼
        MockHttpServletRequest raw = request("10.1.2.3", "1.1.1.1, 198.51.100.7");
        HttpServletRequest wrapped = new HttpServletRequestWrapper(raw) {
            @Override
            public String getRemoteAddr() {
                return "1.1.1.1";
            }

            @Override
            public String getHeader(String name) {
                return null;
            }
        };

        assertThat(resolver.resolve(wrapped)).isEqualTo("198.51.100.7");
    }

    @Test
    void IPv6_루프백도_믿는_앞단이다() {
        assertThat(resolver.resolve(request("0:0:0:0:0:0:0:1", "198.51.100.7"))).isEqualTo("198.51.100.7");
    }

    @Test
    void 잘못된_대역_설정은_시작할_때_막는다() {
        assertThatThrownBy(() -> new ClientIpResolver(List.of("10.0.0.0/40"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClientIpResolver(List.of("proxy.local"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 요청_밖이면_unknown() {
        assertThat(resolver.current()).isEqualTo(ClientIpResolver.UNKNOWN);
    }

    private static MockHttpServletRequest request(String remoteAddr, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        return request;
    }
}
