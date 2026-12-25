package com.klmin.commerce.productservice.product.domain;

/** 상품 정보 표의 한 줄 (예: 소재 / 스테인리스). 상품마다 항목이 달라 이름도 관리자가 적는다 (ADR 0047) */
public record ProductSpec(String name, String value) {

    public static final int MAX_NAME_LENGTH = 30;
    public static final int MAX_VALUE_LENGTH = 200;

    public ProductSpec {
        name = DetailText.required("spec name", name, MAX_NAME_LENGTH);
        value = DetailText.required("spec value", value, MAX_VALUE_LENGTH);
    }
}
