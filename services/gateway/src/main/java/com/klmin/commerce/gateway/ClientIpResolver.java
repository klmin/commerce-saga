package com.klmin.commerce.gateway;

import org.springframework.http.server.reactive.ServerHttpRequest;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * rate limit 키에 쓸 클라이언트 IP (ADR 0008, 0011).
 * <p>기본은 TCP 연결 주소다. {@code X-Forwarded-For} 는 아무나 쓸 수 있으므로, 연결 주소가 믿는 프록시
 * ({@code gateway.trusted-proxies}, 예: Caddy·Envoy·ALB)일 때만 그 헤더를 본다. 그러지 않으면 앞단을 거친 모든 사용자가
 * 앞단 주소 하나의 버킷을 나눠 쓴다.
 * <p>앞단이 여러 겹일 수 있다(EC2: ALB → Caddy → Gateway 면 헤더가 {@code 브라우저, ALB}). 헤더를 <b>오른쪽부터</b> 읽으며
 * 믿는 프록시 주소는 건너뛰고, 처음 나오는 믿지 않는 주소를 클라이언트로 본다. 오른쪽 값은 믿는 프록시들이 붙인 것이라 믿을 수 있고,
 * 그보다 왼쪽(브라우저가 마음대로 넣을 수 있는 값)까지는 가지 않는다. IP 가 아닌 값을 만나면 그 오른쪽의 믿는 프록시에서 멈추고,
 * 전부 믿는 주소면 맨 왼쪽을 쓴다 (auth-service 의 같은 이름 클래스와 같은 규칙, ADR 0032).
 */
final class ClientIpResolver {

    // 주소 모양만 먼저 거른다. InetAddress.getByName 이 호스트 이름을 DNS 로 찾지 않게 한다
    private static final Pattern IP_LITERAL = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    private final List<Cidr> trustedProxies;

    ClientIpResolver(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies.stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Cidr::parse)
                .toList();
    }

    /** 연결이 믿는 프록시에서 왔나 (그 프록시가 넘긴 X-Forwarded-* 를 믿어도 되나) */
    boolean fromTrustedProxy(ServerHttpRequest request) {
        InetSocketAddress remote = request.getRemoteAddress();
        return remote != null && remote.getAddress() != null && trusted(remote.getAddress());
    }

    String resolve(ServerHttpRequest request) {
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return "unknown";
        }
        InetAddress client = remote.getAddress();
        if (trusted(client)) {
            List<String> hops = forwardedHops(request.getHeaders().get("X-Forwarded-For"));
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

    /** 헤더가 여러 줄이면 이어 붙인 뒤 쉼표로 나눈다 (왼쪽 = 브라우저 쪽) */
    private static List<String> forwardedHops(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(String.join(",", values).split(",")).map(String::trim).toList();
    }

    private static InetAddress parseLiteral(String value) {
        if (!IP_LITERAL.matcher(value).matches()) {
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
                throw new IllegalArgumentException("gateway.trusted-proxies 에 IP 가 아닌 값: " + value);
            }
            int bits = address.getAddress().length * 8;
            int prefix;
            try {
                prefix = slash < 0 ? bits : Integer.parseInt(value.substring(slash + 1));
            } catch (NumberFormatException e) {
                prefix = -1;
            }
            if (prefix < 0 || prefix > bits) {
                throw new IllegalArgumentException("gateway.trusted-proxies 의 prefix 가 잘못됨: " + value);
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
