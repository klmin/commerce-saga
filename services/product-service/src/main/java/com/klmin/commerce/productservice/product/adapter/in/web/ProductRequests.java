package com.klmin.commerce.productservice.product.adapter.in.web;

import com.klmin.commerce.productservice.product.domain.CategoryCode;
import com.klmin.commerce.productservice.product.domain.Money;
import com.klmin.commerce.productservice.product.domain.Product;
import com.klmin.commerce.productservice.product.domain.ProductDetail;
import com.klmin.commerce.productservice.product.domain.ProductSpec;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 관리자 요청 본문 */
final class ProductRequests {

    private ProductRequests() {}

    record Register(
            @NotBlank @Size(max = Product.MAX_NAME_LENGTH) String name,
            @Size(max = Product.MAX_DESCRIPTION_LENGTH) String description,
            @NotNull @Positive @Max(Money.MAX) Long price,
            // 없으면 기타(etc). 있는 코드인지는 서비스가 본다 (ADR 0021)
            @Size(max = CategoryCode.MAX_LENGTH) String categoryCode) {}

    record Describe(
            @NotBlank @Size(max = Product.MAX_NAME_LENGTH) String name,
            @Size(max = Product.MAX_DESCRIPTION_LENGTH) String description,
            // 없으면 그대로
            @Size(max = CategoryCode.MAX_LENGTH) String categoryCode) {}

    /** 상세 정보를 통째로 바꾼다 (ADR 0047). 보내지 않은 항목은 지워진다 */
    record ChangeDetail(
            @NotNull @Size(max = ProductDetail.MAX_BODY_LENGTH)
            String body,

            @NotNull @Size(max = ProductDetail.MAX_SPECS) List<@NotNull @Valid Spec> specs) {

        record Spec(
                @NotBlank @Size(max = ProductSpec.MAX_NAME_LENGTH)
                String name,

                @NotBlank @Size(max = ProductSpec.MAX_VALUE_LENGTH)
                String value) {}
    }

    record ChangePrice(@NotNull @Positive @Max(Money.MAX) Long price) {}

    record ChangeSaleStatus(@NotNull Boolean onSale) {}
}
