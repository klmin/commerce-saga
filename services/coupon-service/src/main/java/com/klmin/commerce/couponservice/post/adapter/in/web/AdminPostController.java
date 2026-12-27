package com.klmin.commerce.couponservice.post.adapter.in.web;

import com.klmin.commerce.couponservice.post.application.port.in.AdminPostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ManagePostsUseCase;
import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 게시물 관리 (ADMIN, Gateway {@code /api/admin/posts/**}, ADR 0059). 규칙 위반은 400, 없는 게시물은 404 */
@RestController
@RequestMapping("/admin/posts")
class AdminPostController {

    private final ManagePostsUseCase useCase;

    AdminPostController(ManagePostsUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping
    List<AdminPostResult> list() {
        return useCase.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AdminPostResult create(@RequestBody @Validated PostRequest request) {
        return useCase.create(request.toContent());
    }

    @PutMapping("/{postId}")
    AdminPostResult edit(@PathVariable UUID postId, @RequestBody @Validated PostRequest request) {
        return useCase.edit(postId, request.toContent());
    }

    @PutMapping("/{postId}/enabled")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setEnabled(@PathVariable UUID postId, @RequestBody @Validated EnabledRequest request) {
        useCase.setEnabled(postId, request.enabled());
    }

    record PostRequest(
            Placement placement,
            String title,
            String description,
            UUID couponId,
            String linkPath,
            BannerTone tone,
            @NotNull Integer sortOrder,
            Instant startsAt,
            Instant endsAt) {

        PostContent toContent() {
            return new PostContent(
                    placement, title, description, couponId, linkPath, tone, sortOrder, startsAt, endsAt);
        }
    }

    record EnabledRequest(@NotNull Boolean enabled) {}
}
