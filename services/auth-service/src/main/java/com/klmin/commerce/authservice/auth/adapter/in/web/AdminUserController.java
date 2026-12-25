package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.FindNicknamesUseCase;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면이 회원 id 대신 보일 이름 (ADR 0049). access token 의 ADMIN 만 ({@code AuthorizationServerConfig}). 이메일·아이디는 주지 않는다 */
@RestController
@RequestMapping("/admin/users")
class AdminUserController {

    private final FindNicknamesUseCase useCase;

    AdminUserController(FindNicknamesUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/nicknames")
    Map<UUID, String> nicknames(@RequestParam Set<UUID> ids) {
        return useCase.nicknames(ids);
    }
}
