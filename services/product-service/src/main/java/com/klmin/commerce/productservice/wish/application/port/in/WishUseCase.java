package com.klmin.commerce.productservice.wish.application.port.in;

import java.util.List;
import java.util.UUID;

/** 찜 (ADR 0050). 늘 부른 회원의 것만 다룬다 */
public interface WishUseCase {

    /** 한 회원의 최대 찜 수. 목록을 쪽 없이 한 번에 줄 수 있게 막는다 */
    int MAX_WISHES = 200;

    /** 찜한 상품 id, 최근 것부터 */
    List<UUID> wishes(UUID userId);

    /** 이미 찜했으면 그대로 둔다. 없는 상품이면 404, {@link #MAX_WISHES} 를 넘으면 409 */
    void add(UUID userId, UUID productId);

    /** 찜하지 않았어도 성공이다 */
    void remove(UUID userId, UUID productId);
}
