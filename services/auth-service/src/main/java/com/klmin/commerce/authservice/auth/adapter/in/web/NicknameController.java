package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.FindNicknamesUseCase;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 회원 id → 닉네임. 로그인 없이 읽는다({@code AuthorizationServerConfig}): 리뷰를 쓴 사람은 누구에게나 보인다 (ADR 0051) */
@RestController
class NicknameController {

    private final FindNicknamesUseCase useCase;

    NicknameController(FindNicknamesUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/users/nicknames")
    Map<UUID, String> nicknames(@RequestParam Set<UUID> ids) {
        return useCase.nicknames(ids);
    }
}
