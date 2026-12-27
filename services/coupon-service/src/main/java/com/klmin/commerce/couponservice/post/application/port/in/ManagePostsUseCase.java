package com.klmin.commerce.couponservice.post.application.port.in;

import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.util.List;
import java.util.UUID;

/** 관리자의 게시물 관리 (ADR 0059). 쿠폰은 있는 쿠폰이어야 한다(아니면 400) */
public interface ManagePostsUseCase {

    /** 켜진 상태로 만든다. 기간이 되면 보인다 */
    AdminPostResult create(PostContent content);

    /** 내용을 통째로 바꾼다. 켜짐·꺼짐은 그대로 */
    AdminPostResult edit(UUID postId, PostContent content);

    /** 끄면 기간 안이어도 보이지 않는다 */
    void setEnabled(UUID postId, boolean enabled);

    /** 꺼졌거나 기간이 지난 것까지 */
    List<AdminPostResult> list();
}
