package com.klmin.commerce.authservice.common.web;

import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 로그인 실패를 셀 클라이언트 IP (ADR 0032). Gateway 의 같은 이름 클래스와 같은 규칙이다(서비스끼리 모듈을 나누지 않아 따로 둔다).
 * <ul>
 *   <li>기본은 TCP 연결 주소. {@code X-Forwarded-For} 는 아무나 쓸 수 있으므로 연결 주소가 믿는 앞단
 *       ({@code auth.trusted-proxies}: compose 의 Caddy, k8s 의 Envoy, EC2 의 ALB·Caddy)일 때만 그 헤더를 본다.
 *       <b>오른쪽부터</b> 믿는 앞단 주소를 건너뛰고 처음 나오는 믿지 않는 주소가 클라이언트다. 앞단이 여러 겹이면(EC2 ALB → Caddy)
 *       맨 오른쪽은 안쪽 앞단 주소다. 그보다 왼쪽은 브라우저가 써 보낸 값일 수 있어 보지 않는다(Envoy 는 들어온 값 뒤에 붙인다)</li>
 *   <li>{@code server.request.header.forwarded.strategy=framework} 의 필터가 요청을 감싸 연결 주소를 {@code X-Forwarded-For}
 *       맨 왼쪽 값으로 바꾸고 그 헤더를 숨긴다. 그래서 감싸기 전의 원래 요청에서 연결 주소와 헤더를 읽는다</li>
 * </ul>
 */
@Component
public class ClientIpResolver {

    public static final String UNKNOWN = "unknown";
    // 주소 모양만 먼저 거른다. InetAddress.getByName 이 호스트 이름을 DNS 로 찾지 않게 한다
    private static final Pattern IP_LITERAL = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    private final List<Cidr> trustedProxies;

    public ClientIpResolver(@Value("${auth.trusted-proxies:127.0.0.1,::1}") List<String> trustedProxies) {
        this.trustedProxies = trustedProxies.stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Cidr::parse)
                .toList();
    }

    /** 지금 처리 중인 HTTP 요청의 클라이언트 IP. 요청 밖이면 {@link #UNKNOWN} */
    public String current() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? resolve(attributes.getRequest()) : UNKNOWN;
    }

    public String resolve(HttpServletRequest request) {
        HttpServletRequest raw = unwrapped(request);
        InetAddress peer = parseLiteral(raw.getRemoteAddr());
        if (peer == null) {
            return UNKNOWN;
        }
        InetAddress client = peer;
        if (trusted(peer)) {
            // 오른쪽부터: 믿는 앞단이 붙인 값만 믿는다. 믿지 않는 주소를 만나면 그것이 클라이언트, 주소가 아니면 그 오른쪽 앞단에서 멈춘다
            List<String> hops = forwardedHops(raw);
            for (int i = hops.size() - 1; i >= 0; i--) {
                InetAddress hop = parseLiteral(hops.get(i));
                if (hop == null) {
                    break;
                }
                client = hop;
                if (!trusted(hop)) {
                    break;
                }
            }
        }
        return client.getHostAddress();
    }

    private boolean trusted(InetAddress address) {
        return trustedProxies.stream().anyMatch(cidr -> cidr.contains(address));
    }

    private static HttpServletRequest unwrapped(HttpServletRequest request) {
        HttpServletRequest current = request;
        while (current instanceof ServletRequestWrapper wrapper
                && wrapper.getRequest() instanceof HttpServletRequest inner) {
            current = inner;
        }
        return current;
    }

    /** 헤더 여러 줄을 이어 쉼표로 나눈 주소들 (왼쪽 = 처음 본 앞단 쪽) */
    private static List<String> forwardedHops(HttpServletRequest request) {
        List<String> hops = new ArrayList<>();
        if (request.getHeaders("X-Forwarded-For") == null) {
            return hops;
        }
        for (String line : Collections.list(request.getHeaders("X-Forwarded-For"))) {
            for (String hop : line.split(",")) {
                hops.add(hop.trim());
            }
        }
        return hops;
    }

    private static InetAddress parseLiteral(String value) {
        if (value == null || !IP_LITERAL.matcher(value).matches()) {
            return null;
        }
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    /** {@code 10.0.0.0/8}, {@code ::1/128} 또는 주소 하나 */
    record Cidr(byte[] network, int prefix) {

        static Cidr parse(String value) {
            int slash = value.indexOf('/');
            InetAddress address = parseLiteral(slash < 0 ? value : value.substring(0, slash));
            if (address == null) {
                throw new IllegalArgumentException("auth.trusted-proxies 에 IP 가 아닌 값: " + value);
            }
            int bits = address.getAddress().length * 8;
            int prefix;
            try {
                prefix = slash < 0 ? bits : Integer.parseInt(value.substring(slash + 1));
            } catch (NumberFormatException e) {
                prefix = -1;
            }
            if (prefix < 0 || prefix > bits) {
                throw new IllegalArgumentException("auth.trusted-proxies 의 prefix 가 잘못됨: " + value);
            }
            return new Cidr(address.getAddress(), prefix);
        }

        boolean contains(InetAddress address) {
            byte[] bytes = address.getAddress();
            if (bytes.length != network.length) {
                return false;
            }
            int full = prefix / 8;
            for (int i = 0; i < full; i++) {
                if (bytes[i] != network[i]) {
                    return false;
                }
            }
            int rest = prefix % 8;
            if (rest == 0) {
                return true;
            }
            int mask = (0xFF << (8 - rest)) & 0xFF;
            return (bytes[full] & mask) == (network[full] & mask);
        }
    }
}
