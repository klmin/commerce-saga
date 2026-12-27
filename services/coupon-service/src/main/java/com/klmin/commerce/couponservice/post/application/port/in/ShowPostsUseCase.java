package com.klmin.commerce.couponservice.post.application.port.in;

import java.util.List;

public interface ShowPostsUseCase {

    /** 지금 보일 게시물 (순서대로) */
    List<PostResult> showing();
}
