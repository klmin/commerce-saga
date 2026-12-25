package com.klmin.commerce.productservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.productservice.common.error.DomainValidationException;
import com.klmin.commerce.productservice.product.application.ProductNotFoundException;
import com.klmin.commerce.productservice.product.application.port.in.ChangeProductDetailCommand;
import com.klmin.commerce.productservice.product.application.port.in.GetProductUseCase;
import com.klmin.commerce.productservice.product.application.port.in.ManageProductUseCase;
import com.klmin.commerce.productservice.product.application.port.in.ProductAuditResult;
import com.klmin.commerce.productservice.product.application.port.in.ProductDetailResult;
import com.klmin.commerce.productservice.product.application.port.in.ProductDetailUseCase;
import com.klmin.commerce.productservice.product.application.port.in.ProductResult;
import com.klmin.commerce.productservice.product.application.port.in.RegisterProductCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 상세 정보 저장·읽기, 관리 이력, 동시 수정, 시드 (ADR 0047) */
@SpringBootTest(properties = "management.logging.export.enabled=false")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class ProductDetailIntegrationTest {

    private static final UUID ADMIN = UUID.fromString("01900000-0000-7000-8001-000000000100");

    @Autowired
    ManageProductUseCase manage;

    @Autowired
    GetProductUseCase query;

    @Autowired
    ProductDetailUseCase details;

    private ProductResult product() {
        return manage.register(new RegisterProductCommand("상세 상품", "한 줄", 7_000, ADMIN));
    }

    private static ChangeProductDetailCommand change(UUID id, String body, ChangeProductDetailCommand.Spec... specs) {
        return new ChangeProductDetailCommand(id, body, List.of(specs), ADMIN);
    }

    private static ChangeProductDetailCommand.Spec spec(String name, String value) {
        return new ChangeProductDetailCommand.Spec(name, value);
    }

    @Test
    void 쓰기_전에는_비어_있고_저장하면_적은_순서대로_읽힌다() {
        ProductResult created = product();
        assertThat(details.detail(created.id())).isEqualTo(new ProductDetailResult("", List.of()));
        ProductResult before = query.get(created.id());

        details.changeDetail(
                change(created.id(), "첫 줄\n둘째 줄", spec("용량", "1L"), spec("소재", "유리"), spec("가격대", "\"중\"")));

        assertThat(details.detail(created.id()))
                .isEqualTo(new ProductDetailResult(
                        "첫 줄\n둘째 줄",
                        List.of(
                                new ProductDetailResult.Spec("용량", "1L"),
                                new ProductDetailResult.Spec("소재", "유리"),
                                new ProductDetailResult.Spec("가격대", "\"중\""))));
        // 상품 행은 그대로 (검색 CDC 로 나갈 변경이 없다)
        assertThat(query.get(created.id())).isEqualTo(before);
    }

    @Test
    void 바뀐_때만_전후_값이_관리_이력에_남고_다른_이력에는_상세_정보가_없다() {
        ProductResult created = product();
        details.changeDetail(change(created.id(), "처음", spec("용량", "1L")));
        details.changeDetail(change(created.id(), " 처음 ", spec("용량", "1L")));
        details.changeDetail(change(created.id(), "나중"));

        List<ProductAuditResult> audit = query.auditLog(created.id(), 0, 10).items();
        assertThat(audit)
                .extracting(ProductAuditResult::action)
                .containsExactly("DETAIL_CHANGED", "DETAIL_CHANGED", "REGISTERED");
        ProductAuditResult last = audit.getFirst();
        assertThat(last.changedBy()).isEqualTo(ADMIN);
        assertThat(last.before().detail())
                .isEqualTo(new ProductDetailResult("처음", List.of(new ProductDetailResult.Spec("용량", "1L"))));
        assertThat(last.after().detail()).isEqualTo(new ProductDetailResult("나중", List.of()));
        assertThat(last.after().name()).isEqualTo("상세 상품");
        assertThat(audit.getLast().after().detail()).isNull();
    }

    @Test
    void 동시에_바꿔도_이력이_이어진다() {
        ProductResult created = product();
        CompletableFuture.allOf(IntStream.range(0, 8)
                        .mapToObj(i ->
                                CompletableFuture.runAsync(() -> details.changeDetail(change(created.id(), "내용 " + i))))
                        .toArray(CompletableFuture[]::new))
                .join();

        List<ProductAuditResult> audit = query.auditLog(created.id(), 0, 10).items();
        String now = details.detail(created.id()).body();
        // 이력의 끝은 지금 값 하나뿐이고, 나머지 "후"는 모두 다른 이력의 "전"이다
        List<String> after = new ArrayList<>(audit.stream()
                .filter(a -> a.action().equals("DETAIL_CHANGED"))
                .map(a -> a.after().detail().body())
                .toList());
        audit.stream()
                .filter(a -> a.action().equals("DETAIL_CHANGED"))
                .map(a -> a.before().detail().body())
                .forEach(after::remove);
        assertThat(after).containsExactly(now);
    }

    @Test
    void 없는_상품과_잘못된_값은_거절하고_저장하지_않는다() {
        UUID missing = UUID.fromString("01900000-0000-7000-8000-000000000999");
        assertThatThrownBy(() -> details.detail(missing)).isInstanceOf(ProductNotFoundException.class);
        assertThatThrownBy(() -> details.changeDetail(change(missing, "내용")))
                .isInstanceOf(ProductNotFoundException.class);

        ProductResult created = product();
        assertThatThrownBy(() -> details.changeDetail(change(created.id(), "내용", spec("소재", "면"), spec("소재", "마"))))
                .isInstanceOf(DomainValidationException.class);
        assertThat(details.detail(created.id()).body()).isEmpty();
    }

    @Test
    void 시드_상품은_모두_상세_정보가_있다() {
        for (int n = 1; n <= 25; n++) {
            UUID id = UUID.fromString("01900000-0000-7000-8000-%012d".formatted(n));
            ProductDetailResult detail = details.detail(id);
            assertThat(detail.body()).as("상품 %d", n).isNotBlank();
            assertThat(detail.specs()).as("상품 %d", n).isNotEmpty();
            assertThat(query.get(id).description()).as("상품 %d", n).isNotBlank();
        }
    }
}
