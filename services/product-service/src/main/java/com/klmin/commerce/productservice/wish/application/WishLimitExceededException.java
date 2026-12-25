package com.klmin.commerce.productservice.wish.application;

import com.klmin.commerce.productservice.common.error.ConflictException;

public class WishLimitExceededException extends ConflictException {

    public WishLimitExceededException(int limit) {
        super("찜은 " + limit + "개까지 할 수 있습니다. 다른 상품의 찜을 지운 뒤 다시 눌러 주세요.");
    }
}
