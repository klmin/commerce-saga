package com.klmin.commerce.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Gateway 의 클라이언트 인증 키 (private_key_jwt, ADR 0033). Gateway 가 SAS 토큰 요청에 이 키로 서명한 client_assertion 을
 * 붙이고, auth-service 는 Gateway 의 {@code /bff/jwks}({@link ClientJwksController})에서 공개키를 받아 검증한다.
 * 그래서 두 앱이 같은 비밀값을 나눠 갖지 않고, 키를 바꿀 때 auth-service 를 다시 띄우지 않는다.
 * auth-service 의 서명 키 설정(ADR 0008)과 규칙이 같다(서비스끼리 모듈을 공유하지 않아 따로 둔다)
 */
@Configuration(proxyBeanMethods = false)
class ClientKeyConfig {

    private static final Logger log = LoggerFactory.getLogger(ClientKeyConfig.class);

    /**
     * @param signingKey 서명용 현재 키 (개인키 포함)
     * @param publicKeys JWKS 로 내보낼 공개키: 현재 + 함께 내보낼 키(다음·이전)
     */
    record ClientKeys(RSAKey signingKey, JWKSet publicKeys) {
    }

    @Bean
    ClientKeys clientKeys(BffProperties properties, ResourceLoader resourceLoader) {
        BffProperties.ClientKey config = properties.clientKey();
        RSAKey signingKey = signingKey(config, resourceLoader);
        List<JWK> publicKeys = new ArrayList<>();
        publicKeys.add(signingKey.toPublicJWK());
        for (BffProperties.ClientKey.PublishedKey published : config.publishedKeys()) {
            RSAPublicKey key = readPublicKey(read(resourceLoader, published.publicKeyLocation()));
            publicKeys.add(new RSAKey.Builder(key).keyID(published.keyId())
                    .keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).build());
        }
        log.info("클라이언트 인증 키 kid={} (JWKS 공개키 {}개)", signingKey.getKeyID(), publicKeys.size());
        return new ClientKeys(signingKey, new JWKSet(publicKeys));
    }

    private static RSAKey signingKey(BffProperties.ClientKey config, ResourceLoader resourceLoader) {
        if (config.privateKeyLocation() != null && !config.privateKeyLocation().isBlank()) {
            if (config.keyId() == null || config.keyId().isBlank()) {
                throw new IllegalStateException("gateway.bff.client-key.key-id 가 필요하다 (키를 지정했을 때)");
            }
            return toJwk(readPrivateKey(read(resourceLoader, config.privateKeyLocation())), config.keyId());
        }
        if (config.devKeyFile() == null || config.devKeyFile().isBlank()) {
            // Gateway 가 여럿이면 모두 같은 키여야 한다. 띄울 때마다 만드는 임시 키는 쓰지 않는다
            throw new IllegalStateException("클라이언트 인증 키가 없다. gateway.bff.client-key.private-key-location"
                    + "(GATEWAY_CLIENT_PRIVATE_KEY_LOCATION) + key-id 를 주거나, 로컬 개발이면 dev-key-file 을 둔다");
        }
        Path file = Path.of(config.devKeyFile());
        if (!Files.exists(file)) {
            create(file);
        }
        RSAPrivateCrtKey privateKey;
        try {
            privateKey = readPrivateKey(Files.readString(file, StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new UncheckedIOException("로컬 개발용 클라이언트 키 파일을 읽을 수 없다: " + file, e);
        } catch (IllegalStateException e) {
            throw new IllegalStateException("로컬 개발용 클라이언트 키 파일이 RSA PKCS#8 PEM 이 아니다. 지우면 다음 기동 때 새로 만든다: "
                    + file, e);
        }
        // kid 는 공개키 지문이라 같은 파일이면 같은 kid 다
        RSAKey withoutKid = toJwk(privateKey, null);
        try {
            return toJwk(privateKey, "dev-" + withoutKid.computeThumbprint().toString().substring(0, 16));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 임시 파일에 다 쓴 뒤 최종 이름으로 하드 링크를 건다. 대상이 있으면 OS 가 원자적으로 거절하므로 Gateway 둘이 동시에 처음 떠도
     * (EC2 롤링) 먼저 건 쪽의 키 하나만 남고, 반쯤 쓴 파일을 읽지 않는다
     */
    private static void create(Path file) {
        Path dir = file.toAbsolutePath().getParent();
        Path temp = null;
        try {
            Files.createDirectories(dir);
            temp = Files.createTempFile(dir, file.getFileName().toString(), ".tmp");
            if (temp.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
            }
            Files.writeString(temp, pem(generate()), StandardCharsets.US_ASCII);
            try {
                Files.createLink(file, temp);
            } catch (UnsupportedOperationException e) {
                Files.move(temp, file);
            }
            log.warn("로컬 개발용 클라이언트 인증 키를 새로 만들었다: {}", file);
        } catch (FileAlreadyExistsException e) {
            // 다른 인스턴스가 먼저 만들었다. 그 키를 쓴다
        } catch (IOException e) {
            throw new UncheckedIOException("로컬 개발용 클라이언트 키 파일을 만들 수 없다: " + file, e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 임시 파일 정리 실패는 기동을 막지 않는다
                }
            }
        }
    }

    private static RSAPrivateCrtKey generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return (RSAPrivateCrtKey) generator.generateKeyPair().getPrivate();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String pem(RSAPrivateCrtKey key) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(key.getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----\n";
    }

    private static RSAKey toJwk(RSAPrivateCrtKey privateKey, String keyId) {
        try {
            RSAPublicKey publicKey = (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            RSAKey.Builder builder = new RSAKey.Builder(publicKey).privateKey(privateKey);
            if (keyId != null) {
                builder.keyID(keyId).keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256);
            }
            return builder.build();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("클라이언트 키에서 공개키를 만들 수 없다", e);
        }
    }

    private static String read(ResourceLoader resourceLoader, String location) {
        try {
            return resourceLoader.getResource(location).getContentAsString(StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw new UncheckedIOException("키 파일을 읽을 수 없다: " + location, e);
        }
    }

    static RSAPrivateCrtKey readPrivateKey(String pem) {
        try {
            return (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(der(pem, "PRIVATE KEY")));
        } catch (GeneralSecurityException | ClassCastException e) {
            throw new IllegalStateException("RSA PKCS#8 개인키(PEM)가 아니다", e);
        }
    }

    static RSAPublicKey readPublicKey(String pem) {
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(der(pem, "PUBLIC KEY")));
        } catch (GeneralSecurityException | ClassCastException e) {
            throw new IllegalStateException("RSA 공개키(X.509 PEM)가 아니다", e);
        }
    }

    private static byte[] der(String pem, String type) {
        String begin = "-----BEGIN " + type + "-----";
        String end = "-----END " + type + "-----";
        int from = pem.indexOf(begin);
        int to = pem.indexOf(end);
        if (from < 0 || to < from) {
            throw new IllegalStateException(type + " PEM 이 아니다");
        }
        return Base64.getMimeDecoder().decode(pem.substring(from + begin.length(), to));
    }
}
