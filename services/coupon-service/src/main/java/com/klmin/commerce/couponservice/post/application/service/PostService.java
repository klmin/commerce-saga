package com.klmin.commerce.couponservice.post.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import com.klmin.commerce.couponservice.post.application.PostNotFoundException;
import com.klmin.commerce.couponservice.post.application.port.in.AdminPostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ManagePostsUseCase;
import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ShowPostsUseCase;
import com.klmin.commerce.couponservice.post.application.port.out.PostPort;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PostService implements ManagePostsUseCase, ShowPostsUseCase {

    private final PostPort postPort;
    private final Clock clock;

    PostService(PostPort postPort, Clock clock) {
        this.postPort = postPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public AdminPostResult create(PostContent content) {
        requireCoupon(content);
        UUID id = UuidCreator.getTimeOrderedEpoch();
        postPort.insert(id, content, clock.instant());
        return get(id);
    }

    @Override
    @Transactional
    public AdminPostResult edit(UUID postId, PostContent content) {
        requireCoupon(content);
        if (!postPort.update(postId, content)) {
            throw new PostNotFoundException(postId);
        }
        return get(postId);
    }

    @Override
    @Transactional
    public void setEnabled(UUID postId, boolean enabled) {
        if (!postPort.updateEnabled(postId, enabled)) {
            throw new PostNotFoundException(postId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminPostResult> list() {
        return postPort.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PostResult> showing() {
        return postPort.findShowing(clock.instant());
    }

    private void requireCoupon(PostContent content) {
        if (content.couponId() != null && !postPort.couponExists(content.couponId())) {
            throw new DomainValidationException("없는 쿠폰입니다.");
        }
    }

    private AdminPostResult get(UUID postId) {
        return postPort.find(postId).orElseThrow(() -> new PostNotFoundException(postId));
    }
}
