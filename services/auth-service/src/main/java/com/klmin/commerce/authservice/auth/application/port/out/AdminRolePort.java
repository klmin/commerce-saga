package com.klmin.commerce.authservice.auth.application.port.out;

import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.Change;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.Member;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Instant;
import java.util.List;

/** 관리자 화면의 회원 찾기와 권한을 바꾼 기록 (ADR 0067) */
public interface AdminRolePort {

    List<Member> findAdmins(int limit);

    List<Member> search(String keyword, int limit);

    void recordChange(UserId user, Role role, boolean granted, UserId changedBy, Instant changedAt);

    List<Change> findChanges(long offset, int limit);
}
