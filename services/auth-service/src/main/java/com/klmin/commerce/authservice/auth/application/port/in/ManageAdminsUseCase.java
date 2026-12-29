package com.klmin.commerce.authservice.auth.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 최고 관리자가 다른 회원의 관리자 권한(ADMIN)을 주고 뺀다 (ADR 0067) */
public interface ManageAdminsUseCase {

    int MAX_MEMBERS = 50;
    int CHANGES_SIZE = 20;
    int MAX_PAGE = 10_000;

    /** 아이디가 keyword 로 시작하거나 닉네임에 keyword 가 있는 회원. 비면 지금 관리자들. {@link #MAX_MEMBERS} 명까지 */
    MembersResult members(String keyword);

    /** 이미 관리자면 아무것도 바꾸지 않는다 */
    void grant(UUID actorId, UUID userId);

    /** 관리자가 아니면 아무것도 바꾸지 않는다. 최고 관리자의 권한은 뺄 수 없다 */
    void revoke(UUID actorId, UUID userId);

    /** 최근부터 {@link #CHANGES_SIZE} 건씩 */
    ChangesResult changes(int page);

    /** @param loginId 소셜로만 가입한 회원은 없다 (null) */
    record Member(UUID id, String loginId, String nickname, boolean admin, boolean superAdmin) {}

    record MembersResult(List<Member> items, boolean hasNext) {}

    /** @param user 아이디, 없으면 닉네임. changedBy 도 같다 */
    record Change(long id, String user, boolean granted, String changedBy, Instant changedAt) {}

    record ChangesResult(List<Change> items, boolean hasNext) {}
}
