package com.klmin.commerce.authservice.auth.application.port.in;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 관리자 화면이 회원 id 대신 보일 아이디와 닉네임 (ADR 0049) */
public interface FindMembersUseCase {

    /** 없는 회원은 빠진다. {@link FindNicknamesUseCase#MAX_IDS} 명까지 */
    Map<UUID, MemberResult> members(Set<UUID> userIds);

    /** @param loginId 소셜로만 가입한 회원은 없다 (null) */
    record MemberResult(String loginId, String nickname) {}
}
