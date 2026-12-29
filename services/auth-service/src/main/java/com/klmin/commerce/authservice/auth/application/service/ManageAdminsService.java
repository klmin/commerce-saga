package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.AccountNotFoundException;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.AdminRolePort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ManageAdminsService implements ManageAdminsUseCase {

    private final UserPort users;
    private final AdminRolePort roles;
    private final Clock clock;

    ManageAdminsService(UserPort users, AdminRolePort roles, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public MembersResult members(String keyword) {
        // 하나 더 읽어 더 있는지 안다
        List<Member> found = keyword == null || keyword.isBlank()
                ? roles.findAdmins(MAX_MEMBERS + 1)
                : roles.search(keyword.strip(), MAX_MEMBERS + 1);
        return new MembersResult(found.stream().limit(MAX_MEMBERS).toList(), found.size() > MAX_MEMBERS);
    }

    @Override
    @Transactional
    public void grant(UUID actorId, UUID userId) {
        change(actorId, userId, true);
    }

    @Override
    @Transactional
    public void revoke(UUID actorId, UUID userId) {
        change(actorId, userId, false);
    }

    /** 회원 행을 잠근 뒤 본다: 같은 요청이 동시에 와도 기록이 한 번만 남고, 닉네임 변경 등을 옛 값으로 덮어쓰지 않는다 */
    private void change(UUID actorId, UUID userId, boolean granted) {
        User user = users.findByIdForUpdate(UserId.of(userId)).orElseThrow(AccountNotFoundException::new);
        Instant now = clock.instant();
        User changed = granted ? user.grantAdmin(now) : user.revokeAdmin(now);
        if (changed.roles().equals(user.roles())) {
            return;
        }
        users.save(changed);
        roles.recordChange(user.id(), Role.ADMIN, granted, UserId.of(actorId), now);
    }

    @Override
    @Transactional(readOnly = true)
    public ChangesResult changes(int page) {
        List<Change> found = roles.findChanges((long) page * CHANGES_SIZE, CHANGES_SIZE + 1);
        return new ChangesResult(found.stream().limit(CHANGES_SIZE).toList(), found.size() > CHANGES_SIZE);
    }
}
