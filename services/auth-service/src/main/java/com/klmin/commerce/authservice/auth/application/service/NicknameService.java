package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.in.FindMembersUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.FindNicknamesUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.NicknamePort;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NicknameService implements FindNicknamesUseCase, FindMembersUseCase {

    private final NicknamePort nicknames;

    NicknameService(NicknamePort nicknames) {
        this.nicknames = nicknames;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> nicknames(Set<UUID> userIds) {
        requireWithinLimit(userIds);
        return userIds.isEmpty() ? Map.of() : nicknames.findNicknames(userIds);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, MemberResult> members(Set<UUID> userIds) {
        requireWithinLimit(userIds);
        return userIds.isEmpty() ? Map.of() : nicknames.findMembers(userIds);
    }

    private static void requireWithinLimit(Set<UUID> userIds) {
        if (userIds.size() > MAX_IDS) {
            throw new DomainValidationException("ids must be at most " + MAX_IDS);
        }
    }
}
