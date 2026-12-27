package com.klmin.commerce.couponservice.post.adapter.in.web;

import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ShowPostsUseCase;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 지금 보일 게시물(이벤트·배너·공지·팝업). 로그인하지 않아도 읽는다 (Gateway {@code /api/posts}, ADR 0059) */
@RestController
@RequestMapping("/posts")
class PostController {

    private final ShowPostsUseCase useCase;

    PostController(ShowPostsUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping
    List<PostResult> showing() {
        return useCase.showing();
    }
}
