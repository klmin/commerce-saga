package com.klmin.commerce.authservice.auth.application.port.in;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 다른 화면이 회원 id 옆에 보일 이름 (ADR 0049) */
public interface FindNicknamesUseCase {

    int MAX_IDS = 100;

    /** 없는 회원은 빠진다. {@link #MAX_IDS} 명까지 */
    Map<UUID, String> nicknames(Set<UUID> userIds);
}
