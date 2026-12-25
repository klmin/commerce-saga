package com.klmin.commerce.productservice.wish.adapter.in.web;

import com.klmin.commerce.productservice.common.web.CurrentUserId;
import com.klmin.commerce.productservice.wish.application.port.in.WishUseCase;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 내 찜 (ADR 0050). 회원은 토큰의 sub 뿐이라 남의 찜을 보거나 바꿀 수 없다. 두 번 눌러도 결과가 같다 */
@RestController
@RequestMapping("/wishes")
class WishController {

    private final WishUseCase wishes;

    WishController(WishUseCase wishes) {
        this.wishes = wishes;
    }

    @GetMapping
    WishesResponse myWishes(@CurrentUserId UUID userId) {
        return new WishesResponse(wishes.wishes(userId));
    }

    @PutMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void add(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        wishes.add(userId, productId);
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        wishes.remove(userId, productId);
    }

    /** @param productIds 최근에 찜한 것부터 */
    record WishesResponse(List<UUID> productIds) {}
}
