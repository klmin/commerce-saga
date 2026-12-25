package com.klmin.commerce.authservice.auth.application.port.out;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

public interface NicknamePort {

    /** 없는 회원은 빠진다 */
    Map<UUID, String> findNicknames(Set<UUID> userIds);
}
