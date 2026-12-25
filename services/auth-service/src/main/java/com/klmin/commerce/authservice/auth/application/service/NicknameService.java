package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.in.FindNicknamesUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.NicknamePort;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NicknameService implements FindNicknamesUseCase {

    private final NicknamePort nicknames;

    NicknameService(NicknamePort nicknames) {
        this.nicknames = nicknames;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> nicknames(Set<UUID> userIds) {
        if (userIds.size() > MAX_IDS) {
            throw new DomainValidationException("ids must be at most " + MAX_IDS);
        }
        return userIds.isEmpty() ? Map.of() : nicknames.findNicknames(userIds);
    }
}
