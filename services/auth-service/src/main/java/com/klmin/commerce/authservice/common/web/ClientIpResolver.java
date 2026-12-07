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
 *       ({@code auth.trusted-proxies}: compose 의 Caddy, k8s 의 Envoy)일 때만 그 헤더의 <b>맨 오른쪽</b> 값(앞단이 붙인 주소)을 쓴다.
 *       맨 왼쪽은 브라우저가 써 보낸 값일 수 있다(Envoy 는 들어온 값 뒤에 붙인다)</li>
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
        if (trustedProxies.stream().anyMatch(cidr -> cidr.contains(peer))) {
            InetAddress forwarded = lastForwarded(raw);
            if (forwarded != null) {
                return forwarded.getHostAddress();
            }
        }
        return peer.getHostAddress();
    }

    private static HttpServletRequest unwrapped(HttpServletRequest request) {
        HttpServletRequest current = request;
        while (current instanceof ServletRequestWrapper wrapper
                && wrapper.getRequest() instanceof HttpServletRequest inner) {
            current = inner;
        }
        return current;
    }

    private static InetAddress lastForwarded(HttpServletRequest request) {
        List<String> values = request.getHeaders("X-Forwarded-For") == null ? List.of()
                : new ArrayList<>(Collections.list(request.getHeaders("X-Forwarded-For")));
        if (values.isEmpty()) {
            return null;
        }
        String joined = String.join(",", values);
        return parseLiteral(joined.substring(joined.lastIndexOf(',') + 1).trim());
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
