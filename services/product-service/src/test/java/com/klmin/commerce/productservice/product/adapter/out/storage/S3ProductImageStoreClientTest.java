package com.klmin.commerce.productservice.product.adapter.out.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetUrlRequest;

class S3ProductImageStoreClientTest {

    @Test
    @DisplayName("저장소 주소와 키가 비면 AWS S3 로 가고 고정 키 대신 기본 자격 증명을 쓴다")
    void usesAwsWhenEndpointAndKeyAreBlank() {
        try (S3Client client = S3ProductImageStore.client(properties("", "", ""))) {
            assertThat(url(client)).isEqualTo("https://images.s3.ap-northeast-2.amazonaws.com/products/1/a.jpg");
            assertThat(client.serviceClientConfiguration().credentialsProvider())
                    .isNotInstanceOf(StaticCredentialsProvider.class);
        }
    }

    @Test
    @DisplayName("저장소 주소와 키를 주면 그 저장소에 path-style 로 가고 그 키를 쓴다")
    void usesGivenEndpointAndKey() {
        try (S3Client client = S3ProductImageStore.client(properties("http://rustfs:9000", "id", "secret"))) {
            assertThat(url(client)).isEqualTo("http://rustfs:9000/images/products/1/a.jpg");
            assertThat(client.serviceClientConfiguration().credentialsProvider())
                    .isInstanceOf(StaticCredentialsProvider.class);
        }
    }

    private static String url(S3Client client) {
        return client.utilities()
                .getUrl(GetUrlRequest.builder()
                        .bucket("images")
                        .key("products/1/a.jpg")
                        .build())
                .toString();
    }

    private static ProductImageStoreProperties properties(String endpoint, String accessKey, String secretKey) {
        return new ProductImageStoreProperties(
                endpoint,
                "ap-northeast-2",
                "images",
                accessKey,
                secretKey,
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                false);
    }
}
