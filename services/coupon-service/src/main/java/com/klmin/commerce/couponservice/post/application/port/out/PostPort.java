package com.klmin.commerce.couponservice.post.application.port.out;

import com.klmin.commerce.couponservice.post.application.port.in.AdminPostResult;
import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PostPort {

    void insert(UUID postId, PostContent content, Instant now);

    /** @return 없는 게시물이면 false */
    boolean update(UUID postId, PostContent content);

    /** @return 없는 게시물이면 false */
    boolean updateEnabled(UUID postId, boolean enabled);

    boolean couponExists(UUID couponId);

    Optional<AdminPostResult> find(UUID postId);

    /** 보일 자리, 순서대로 */
    List<AdminPostResult> findAll();

    /** 켜졌고 now 가 기간 안인 것. 순서대로, 순서가 같으면 새로 시작한 것부터 */
    List<PostResult> findShowing(Instant now);
}
