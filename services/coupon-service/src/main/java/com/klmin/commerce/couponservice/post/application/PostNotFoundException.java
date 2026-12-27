package com.klmin.commerce.couponservice.post.application;

import com.klmin.commerce.couponservice.common.error.NotFoundException;
import java.util.UUID;

/** 없는 게시물 (404) */
public class PostNotFoundException extends NotFoundException {

    public PostNotFoundException(UUID postId) {
        super("게시물을 찾을 수 없습니다: " + postId);
    }
}
