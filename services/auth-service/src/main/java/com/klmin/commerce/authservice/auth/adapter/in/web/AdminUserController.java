package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.FindMembersUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.FindMembersUseCase.MemberResult;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면이 회원 id 대신 보일 아이디·닉네임 (ADR 0049). access token 의 ADMIN 만 ({@code AuthorizationServerConfig}). 이메일은 주지 않는다 */
@RestController
@RequestMapping("/admin/users")
class AdminUserController {

    private final FindMembersUseCase useCase;

    AdminUserController(FindMembersUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping
    Map<UUID, MemberResult> members(@RequestParam Set<UUID> ids) {
        return useCase.members(ids);
    }
}
